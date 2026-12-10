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
import java.util.concurrent.TimeUnit;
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
    private SSLSocket socket;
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
            long limite = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(
                ("create_room".equals(tipo) || "join_room".equals(tipo)) ? 20000 : TIEMPO_PETICION);
            salida.write(bytes);
            salida.write('\n');
            salida.flush();
            JsonNode respuesta;
            try { respuesta = mapper.readTree(leerMensaje(limite)); }
            catch (com.fasterxml.jackson.core.JsonProcessingException e)
            { throw new IOException("JSON de respuesta invalido."); }
            if (respuesta == null || !respuesta.isObject()
                || !respuesta.path("version").isIntegralNumber()
                || !respuesta.path("version").canConvertToInt()
                || respuesta.path("version").intValue() != 1
                || !respuesta.path("id").isTextual()
                || !id.equals(respuesta.path("id").textValue())
                || !respuesta.path("type").isTextual()
                || !respuesta.path("payload").isObject())
                throw new IOException("Respuesta TLS invalida.");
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

    // Lee una linea NDJSON completa y limitada en UTF-8 estricto.
    private String leerMensaje(long limite) throws IOException
    {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        while (true)
        {
            long restante = limite - System.nanoTime();
            if (restante <= 0) throw new SocketTimeoutException("Tiempo de peticion agotado.");
            socket.setSoTimeout((int) Math.max(1L, TimeUnit.NANOSECONDS.toMillis(restante)));
            int b = entrada.read();
            if (b == -1) throw new EOFException("Respuesta TLS incompleta.");
            if (b == '\n') break;
            if (b == 0 || buffer.size() > MAX_MENSAJE)
                throw new IOException("Mensaje TLS invalido o demasiado grande.");
            buffer.write(b);
        }
        byte[] bytes = buffer.toByteArray();
        int longitud = bytes.length;
        if (longitud > 0 && bytes[longitud - 1] == '\r') longitud--;
        if (longitud == 0 || longitud > MAX_MENSAJE)
            throw new IOException("Longitud de mensaje invalida.");
        String texto = StandardCharsets.UTF_8.newDecoder()
            .decode(ByteBuffer.wrap(bytes, 0, longitud)).toString();
        if (texto.charAt(0) == '\uFEFF' || texto.indexOf('\r') >= 0)
            throw new IOException("Formato NDJSON invalido.");
        return texto;
    }

    @Override
    public synchronized void close() throws IOException
    {
        SSLSocket anterior = socket;
        socket = null;
        entrada = null;
        salida = null;
        if (anterior != null) anterior.close();
    }
}
