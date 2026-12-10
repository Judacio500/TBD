package io.github.judacio500.yahplatform.client.network;

import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;

// Canal C04: recibe estados autenticados; conserva solamente el mas reciente.
public final class UdpClient implements AutoCloseable {
    private static final int MAX = 1200;
    private static final long MAX_SEQ = 9007199254740991L;
    private final DatagramSocket socket;
    private final String canal, sala;
    private final byte[] clave;
    private final Mac mac;
    private final ObjectMapper mapper = new ObjectMapper()
        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private final AtomicReference<JsonNode> ultimo;
    private volatile boolean activo = true, enlazado;
    private volatile long recibidos, descartados, ultimaRecepcion;
    private long secuenciaEnvio, secuenciaRecibida = -1;
    private final Thread hilo;

    public UdpClient(String servidor, JsonNode ingreso) throws IOException {
        JsonNode udp = ingreso.path("udp");
        canal = udp.path("channel_id").textValue();
        sala = ingreso.path("room_id").textValue();
        if (canal == null || sala == null || !udp.path("key").asText().matches("[0-9a-f]{64}")
            || udp.path("port").asInt() != 5002) throw new IOException("Canal UDP invalido.");
        clave = HexFormat.of().parseHex(udp.path("key").textValue());
        ultimo = new AtomicReference<>(ingreso.path("snapshot").deepCopy());
        try {
            mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(clave, "HmacSHA256"));
        } catch (GeneralSecurityException e) { Arrays.fill(clave, (byte)0); throw new IOException("HMAC no disponible.", e); }
        DatagramSocket temporal = null;
        try {
            temporal = new DatagramSocket();
            temporal.connect(InetAddress.getByName(servidor), 5002);
            temporal.setSoTimeout(250);
            socket = temporal;
        } catch (IOException | RuntimeException e) {
            if (temporal != null) temporal.close();
            Arrays.fill(clave, (byte)0);
            throw e;
        }
        hilo = new Thread(this::recibir, "estados-udp");
        hilo.setDaemon(true);
        hilo.start();
    }

    private static boolean numero(JsonNode n) {
        return n.isIntegralNumber() && n.canConvertToLong() && n.longValue() >= 0 && n.longValue() <= MAX_SEQ;
    }

    private void enviarBind() throws IOException {
        if (secuenciaEnvio > MAX_SEQ) throw new IOException("Secuencia UDP agotada.");
        ObjectNode datos = mapper.createObjectNode().put("channel_id", canal)
            .put("room_id", sala).put("seq", secuenciaEnvio++);
        ObjectNode mensaje = mapper.createObjectNode().put("version", 1).put("type", "udp_bind");
        mensaje.set("payload", datos);
        byte[] cuerpo = mapper.writeValueAsBytes(mensaje);
        byte[] firma = mac.doFinal(cuerpo);
        byte[] paquete = new byte[32 + cuerpo.length];
        System.arraycopy(firma, 0, paquete, 0, 32);
        System.arraycopy(cuerpo, 0, paquete, 32, cuerpo.length);
        if (paquete.length > MAX) throw new IOException("Datagrama demasiado grande.");
        socket.send(new DatagramPacket(paquete, paquete.length));
    }

    private void recibir() {
        byte[] buffer = new byte[MAX + 1]; // Detecta datagramas que exceden el limite.
        DatagramPacket paquete = new DatagramPacket(buffer, buffer.length);
        long siguienteBind = 0;
        try {
            while (activo) {
                long ahora = System.nanoTime();
                if (enlazado && ahora - ultimaRecepcion > TimeUnit.SECONDS.toNanos(3)) enlazado = false;
                if (!enlazado && ahora >= siguienteBind) {
                    siguienteBind = ahora + TimeUnit.SECONDS.toNanos(1);
                    try { enviarBind(); } catch (PortUnreachableException e) { /* Reintentar. */ }
                }
                try {
                    paquete.setLength(buffer.length);
                    socket.receive(paquete); // Socket conectado: acepta solo el origen configurado.
                    if (!procesar(buffer, paquete.getLength())) descartados++;
                } catch (SocketTimeoutException | PortUnreachableException e) { /* Reintentar bind. */ }
            }
        } catch (IOException e) { /* La interfaz informa que el canal no esta disponible. */ }
        finally { activo = false; enlazado = false; socket.close(); Arrays.fill(clave, (byte)0); }
    }

    private boolean procesar(byte[] buffer, int longitud) {
        if (longitud <= 32 || longitud > MAX) return false;
        byte[] cuerpo = Arrays.copyOfRange(buffer, 32, longitud);
        if (!MessageDigest.isEqual(Arrays.copyOf(buffer, 32), mac.doFinal(cuerpo))) return false;
        try {
            String texto = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(cuerpo)).toString();
            if (texto.startsWith("\uFEFF") || texto.indexOf('\n') >= 0 || texto.indexOf('\r') >= 0 || texto.indexOf('\0') >= 0) return false;
            JsonNode mensaje = mapper.readTree(texto);
            if (mensaje == null || !mensaje.isObject() || !mensaje.path("version").isIntegralNumber()
                || !mensaje.path("version").canConvertToInt() || mensaje.path("version").intValue() != 1
                || mensaje.has("id") || !mensaje.path("type").isTextual()) return false;
            JsonNode datos = mensaje.path("payload"), seq = datos.path("seq");
            if (!datos.isObject() || !canal.equals(datos.path("channel_id").textValue())
                || !sala.equals(datos.path("room_id").textValue()) || !numero(seq)
                || seq.longValue() <= secuenciaRecibida) return false;
            String tipo = mensaje.path("type").textValue();
            if ("udp_bound".equals(tipo)) {
                secuenciaRecibida = seq.longValue(); ultimaRecepcion = System.nanoTime(); enlazado = true;
                return true;
            }
            if (!"snapshot".equals(tipo) || !enlazado) return false;
            JsonNode estado = datos.path("snapshot");
            if (!estado.isObject() || !sala.equals(estado.path("room_id").textValue())
                || !numero(estado.path("seq")) || !numero(estado.path("tick")) || !estado.path("world").isObject()) return false;
            secuenciaRecibida = seq.longValue(); ultimaRecepcion = System.nanoTime();
            if (estado.path("seq").longValue() <= ultimo.get().path("seq").longValue()) return false;
            ultimo.set(estado.deepCopy()); recibidos++;
            return true;
        } catch (IOException | RuntimeException e) { return false; }
    }

    public JsonNode ultimoEstado() { return ultimo.get().deepCopy(); }
    public boolean enlazado() { return enlazado && activo; }
    public long recibidos() { return recibidos; }
    public long descartados() { return descartados; }
    public boolean activo() { return activo; }
    @Override public void close() { activo = false; enlazado = false; socket.close(); }
}
