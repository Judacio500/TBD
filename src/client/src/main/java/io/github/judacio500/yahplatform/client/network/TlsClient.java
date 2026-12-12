package io.github.judacio500.yahplatform.client.network;

import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.*;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

// Cliente del canal de control C03. Esta primera etapa admite peticiones
// secuenciales de autenticacion, antes de ingresar a una sala.
public final class TlsClient implements AutoCloseable
{
    private static final int PUERTO = 5000;
    private static final int TIEMPO_CONEXION = 5000;
    private static final int TIEMPO_PETICION = 10000;
    private static final int MAX_MENSAJE = 1048576;

    private final String servidor;
    private final int puerto;
    private final SSLContext contexto;
    private volatile SSLSocket socket;
    private record Pendiente(String id, CompletableFuture<JsonNode> respuesta) {}
    private final AtomicReference<Pendiente> pendiente = new AtomicReference<>();
    private final AtomicReference<JsonNode> snapshotTls = new AtomicReference<>();
    private final ArrayBlockingQueue<JsonNode> eventos = new ArrayBlockingQueue<>(128);

    public JsonNode tomarSnapshot() { return snapshotTls.getAndSet(null); }
    public JsonNode tomarEvento() { return eventos.poll(); }
    private InputStream entrada;
    private OutputStream salida;
    private final ObjectMapper mapper = new ObjectMapper()
        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public TlsClient(String servidor, Path truststore, char[] clave)
        throws IOException, GeneralSecurityException
    {
        this(servidor, PUERTO, truststore, clave);
    }

    // Puerto configurable solamente para las pruebas del paquete.
    TlsClient(String servidor, int puerto, Path truststore, char[] clave)
        throws IOException, GeneralSecurityException
    {
        if (servidor == null || servidor.isBlank() || puerto < 1 || puerto > 65535)
            throw new IllegalArgumentException("Servidor o puerto invalido.");
        this.servidor = servidor;
        this.puerto = puerto;

        // Solo se aceptan certificados de confianza del almacén indicado.
        KeyStore almacen = KeyStore.getInstance("JKS");
        try (InputStream archivo = Files.newInputStream(truststore))
        {
            almacen.load(archivo, clave);
        }
        TrustManagerFactory gestores = TrustManagerFactory.getInstance(
            TrustManagerFactory.getDefaultAlgorithm());
        gestores.init(almacen);
        contexto = SSLContext.getInstance("TLSv1.3");
        contexto.init(null, gestores.getTrustManagers(), null);
    }

    // Establece TLS y verifica el nombre del servidor antes de enviar datos.
    public synchronized void conectar() throws IOException
    {
        if (socket != null)
            throw new IOException("Ya existe una conexion TLS.");
        Socket transporte = new Socket();
        SSLSocket seguro = null;
        try
        {
            transporte.connect(new InetSocketAddress(servidor, puerto), TIEMPO_CONEXION);
            seguro = (SSLSocket) contexto.getSocketFactory().createSocket(
                transporte, servidor, puerto, true);
            seguro.setEnabledProtocols(new String[] {"TLSv1.3"});
            SSLParameters parametros = seguro.getSSLParameters();
            parametros.setEndpointIdentificationAlgorithm("HTTPS");
            seguro.setSSLParameters(parametros);
            seguro.setSoTimeout(TIEMPO_CONEXION);
            seguro.startHandshake();
            entrada = new BufferedInputStream(seguro.getInputStream());
            salida = seguro.getOutputStream();
            socket = seguro;
            seguro.setSoTimeout(250);
            SSLSocket canal = seguro;
            InputStream lector = entrada;
            Thread hilo = new Thread(() -> recibir(canal, lector), "lector-tls");
            hilo.setDaemon(true);
            hilo.start();
        }
        catch (IOException | RuntimeException e)
        {
            try { if (seguro != null) seguro.close(); else transporte.close(); }
            catch (IOException cierre) { e.addSuppressed(cierre); }
            entrada = null;
            salida = null;
            throw e;
        }
    }

    public synchronized boolean ping() throws IOException
    {
        solicitar("ping", "pong", mapper.createObjectNode());
        return true;
    }

    // El registro no inicia una sesion automaticamente.
    public synchronized JsonNode registrar(String usuario, String contrasena)
        throws IOException
    {
        JsonNode respuesta = solicitar("register", "registered", credenciales(usuario, contrasena));
        validarJugador(respuesta);
        return respuesta;
    }

    // La sesion se conserva en esta misma conexion TLS.
    public synchronized JsonNode iniciarSesion(String usuario, String contrasena)
        throws IOException
    {
        JsonNode respuesta = solicitar("login", "authenticated", credenciales(usuario, contrasena));
        validarJugador(respuesta);
        if (!respuesta.path("username").isTextual()
            || !("player".equals(respuesta.path("role").asText())
                 || "admin".equals(respuesta.path("role").asText())))
            throw respuestaInvalida();
        return respuesta;
    }

    public synchronized void cerrarSesion() throws IOException
    {
        try { solicitar("logout", "logged_out", mapper.createObjectNode()); }
        finally { close(); }
    }

    // Solicitudes de sala: la sesion permanece en el mismo canal seguro.
    // Solicita el manifest aprobado por el servidor en la conexion autenticada.
    public synchronized JsonNode solicitarManifest(UUID juego, String version) throws IOException
    {
        if (juego == null || juego.version() != 4 || version == null || version.isBlank())
            throw new IllegalArgumentException("Juego invalido.");
        JsonNode respuesta = solicitar("game_manifest", "manifest", mapper.createObjectNode()
            .put("game_id", juego.toString()).put("game_version", version));
        if (!respuesta.path("manifest").isObject()) throw new IOException("Manifest invalido.");
        return respuesta.get("manifest");
    }

    public synchronized JsonNode crearSala(UUID juego, String version) throws IOException
    {
        if (juego == null || juego.version() != 4 || version == null || version.isBlank())
            throw new IllegalArgumentException("Juego invalido.");
        ObjectNode datos = mapper.createObjectNode().put("game_id", juego.toString())
            .put("game_version", version);
        return solicitar("create_room", "room_joined", datos);
    }

    public synchronized JsonNode unirseSala(UUID sala) throws IOException
    {
        if (sala == null || sala.version() != 4) throw new IllegalArgumentException("Sala invalida.");
        return solicitar("join_room", "room_joined", mapper.createObjectNode().put("room_id", sala.toString()));
    }

    public synchronized void abandonarSala(UUID sala) throws IOException
    {
        if (sala == null || sala.version() != 4) throw new IllegalArgumentException("Sala invalida.");
        JsonNode datos = solicitar("leave_room", "room_left", mapper.createObjectNode().put("room_id", sala.toString()));
        if (!sala.toString().equals(datos.path("room_id").textValue())) throw respuestaInvalida();
    }

    // Evento discreto y recuperacion de estado: independientes de los inputs UDP.
    public synchronized void enviarEvento(UUID sala, long seq, ObjectNode controles) throws IOException {
        ObjectNode datos = mapper.createObjectNode().put("room_id", sala.toString()).put("input_seq", seq);
        datos.set("controls", controles.deepCopy());
        JsonNode respuesta = solicitar("input_event", "input_accepted", datos);
        if (!respuesta.path("input_seq").isIntegralNumber() || respuesta.path("input_seq").longValue() != seq)
            throw respuestaInvalida();
    }

    public synchronized JsonNode recuperarEstado(UUID sala) throws IOException {
        return solicitar("resync", "snapshot_full", mapper.createObjectNode().put("room_id", sala.toString()));
    }

    private ObjectNode credenciales(String usuario, String contrasena)
    {
        if (usuario == null || usuario.length() < 3 || usuario.length() > 32
            || usuario.isBlank() || !usuario.chars().allMatch(c -> c > 0 && c <= 127))
            throw new IllegalArgumentException("Usuario invalido.");
        if (contrasena == null || contrasena.indexOf('\0') >= 0
            || contrasena.codePointCount(0, contrasena.length()) < 12
            || contrasena.codePointCount(0, contrasena.length()) > 128
            || !StandardCharsets.UTF_8.newEncoder().canEncode(contrasena))
            throw new IllegalArgumentException("Contrasena invalida.");
        ObjectNode datos = mapper.createObjectNode();
        datos.put("username", usuario);
        datos.put("password", contrasena);
        return datos;
    }

    private void validarJugador(JsonNode datos) throws IOException
    {
        JsonNode campo = datos.path("player_id");
        if (!campo.isTextual()) throw respuestaInvalida();
        try
        {
            UUID id = UUID.fromString(campo.textValue());
            if (id.version() != 4 || !id.toString().equals(campo.textValue()))
                throw respuestaInvalida();
        }
        catch (IllegalArgumentException e) { throw respuestaInvalida(); }
    }

    private IOException respuestaInvalida()
    {
        IOException error = new IOException("Respuesta de autenticacion invalida.");
        try { close(); } catch (IOException e) { error.addSuppressed(e); }
        return error;
    }

    // El servidor rechazo una peticion valida; se puede reintentar el login.
    public static final class RechazoServidor extends IOException
    {
        public RechazoServidor() { super("El servidor rechazo la peticion TLS."); }
    }

    // En esta etapa solo hay una solicitud pendiente a la vez.
    // No ejecutar estas operaciones directamente en el hilo JavaFX.
    private JsonNode solicitar(String tipo, String esperado, ObjectNode datos)
        throws IOException
    {
        if (socket == null || socket.isClosed())
            throw new IOException("No existe una conexion TLS activa.");
        String id = UUID.randomUUID().toString();
        ObjectNode mensaje = mapper.createObjectNode();
        mensaje.put("version", 1);
        mensaje.put("type", tipo);
        mensaje.put("id", id);
        mensaje.set("payload", datos);
        byte[] bytes = mapper.writeValueAsBytes(mensaje);
        try
        {
            if (bytes.length > MAX_MENSAJE)
                throw new IOException("Peticion demasiado grande.");
            Pendiente p = new Pendiente(id, new CompletableFuture<>());
            if (!pendiente.compareAndSet(null, p)) throw new IOException("Solicitud pendiente.");
            JsonNode respuesta;
            try {
                salida.write(bytes); salida.write('\n'); salida.flush();
                respuesta = p.respuesta().get(("create_room".equals(tipo) || "join_room".equals(tipo)) ? 20000 : TIEMPO_PETICION, TimeUnit.MILLISECONDS);
            } catch (TimeoutException e) { throw new SocketTimeoutException("Tiempo de peticion agotado."); }
              catch (ExecutionException e) { throw new IOException("Conexion TLS interrumpida.", e.getCause()); }
              catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Solicitud interrumpida.", e); }
            finally { pendiente.compareAndSet(p, null); }
            if ("error".equals(respuesta.path("type").textValue()))
                throw new RechazoServidor();
            if (!esperado.equals(respuesta.path("type").textValue()))
                throw new IOException("Tipo de respuesta inesperado.");
            return respuesta.get("payload");
        }
        catch (RechazoServidor e) { throw e; }
        catch (IOException e)
        {
            try { close(); } catch (IOException cierre) { e.addSuppressed(cierre); }
            throw e;
        }
        finally
        {
            // No registrar ni imprimir mensajes con credenciales.
            java.util.Arrays.fill(bytes, (byte) 0);
            datos.remove("password");
        }
    }

    // Un solo lector continuo: separa respuestas con id de eventos sin id.
    private void recibir(SSLSocket canal, InputStream lector) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        long inicio = 0;
        try {
            while (!canal.isClosed()) {
                int b;
                try { b = lector.read(); }
                catch (SocketTimeoutException e) {
                    if (buffer.size() > 0 && System.nanoTime() - inicio > TimeUnit.SECONDS.toNanos(10))
                        throw new IOException("Mensaje TLS incompleto.");
                    continue;
                }
                if (b < 0) throw new EOFException("Conexion TLS cerrada.");
                if (buffer.size() == 0) inicio = System.nanoTime();
                if (System.nanoTime() - inicio > TimeUnit.SECONDS.toNanos(10)) throw new IOException("Mensaje TLS demasiado lento.");
                if (b != '\n') {
                    if (b == 0 || buffer.size() >= MAX_MENSAJE + 1) throw new IOException("Mensaje TLS invalido.");
                    buffer.write(b); continue;
                }
                byte[] bytes = buffer.toByteArray(); buffer.reset();
                int n = bytes.length;
                if (n > 0 && bytes[n-1] == '\r') n--;
                if (n == 0 || n > MAX_MENSAJE) throw new IOException("Longitud TLS invalida.");
                String texto = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes, 0, n)).toString();
                if (texto.charAt(0) == '\uFEFF' || texto.indexOf('\r') >= 0) throw new IOException("NDJSON invalido.");
                JsonNode m = mapper.readTree(texto);
                if (m == null || !m.isObject() || !m.path("version").isIntegralNumber()
                    || !m.path("version").canConvertToInt() || m.path("version").intValue() != 1
                    || !m.path("type").isTextual() || !m.path("payload").isObject()) throw new IOException("Sobre TLS invalido.");
                if (m.has("id")) {
                    Pendiente p = pendiente.get();
                    if (p == null || !m.path("id").isTextual() || !p.id().equals(m.path("id").textValue()) || !p.respuesta().complete(m))
                        throw new IOException("Respuesta TLS sin solicitud correspondiente.");
                } else {
                    String tipo = m.path("type").textValue();
                    if ("snapshot_full".equals(tipo)) {
                        JsonNode dato = m.get("payload");
                        if (!dato.path("seq").isIntegralNumber() || !dato.path("seq").canConvertToLong()) throw new IOException("Snapshot TLS invalido.");
                        snapshotTls.accumulateAndGet(dato, (anterior,nuevo) -> anterior == null
                            || !anterior.path("room_id").equals(nuevo.path("room_id"))
                            || nuevo.path("seq").longValue() > anterior.path("seq").longValue() ? nuevo : anterior);
                    } else if (java.util.Set.of("game_event", "game_over", "room_closed", "error").contains(tipo)) {
                        if (!eventos.offer(m)) throw new IOException("Cola de eventos llena.");
                    } else throw new IOException("Evento TLS inesperado.");
                }
            }
        } catch (IOException | RuntimeException e) {
            Pendiente p = pendiente.get();
            if (p != null) p.respuesta().completeExceptionally(e);
        } finally { try { canal.close(); } catch (IOException ignorado) {} }
    }

    @Override
    public synchronized void close() throws IOException
    {
        SSLSocket anterior = socket;
        socket = null;
        entrada = null;
        salida = null;
        if (anterior != null) anterior.close();
        Pendiente p = pendiente.getAndSet(null);
        if (p != null) p.respuesta().completeExceptionally(new IOException("Conexion cerrada."));
    }
}
