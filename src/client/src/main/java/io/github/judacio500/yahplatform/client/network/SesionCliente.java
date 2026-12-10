package io.github.judacio500.yahplatform.client.network;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.*;
import javafx.application.Platform;
import javafx.stage.Stage;
import io.github.judacio500.yahplatform.client.LauncherApp;

// Conserva la misma conexion TLS entre las pantallas.
public final class SesionCliente
{
    private static volatile SesionCliente actual;
    private final TlsClient cliente;
    private final String usuario;
    private final ScheduledExecutorService reloj;
    private volatile JsonNode ingreso;
    private volatile UdpClient udp;
    private long secEvento;
    private volatile long eventosRecibidos;
    private volatile String ultimoEvento = "ninguno";
    private final com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();

    public static void controles(int x, int y) {
        SesionCliente s = actual;
        if (s != null && s.udp != null) {
            UdpClient canal = s.udp;
            if (canal != null) canal.controles(s.mapper.createObjectNode().put("move_x", x).put("move_y", y));
        }
    }
    public static void eventoPrueba() throws IOException {
        SesionCliente s = exigirSesion();
        synchronized (s) {
            if (s.ingreso == null) throw new IOException("No hay sala.");
            s.cliente.enviarEvento(leerId(s.ingreso.path("room_id")), s.secEvento++, s.mapper.createObjectNode().put("jump", true));
        }
    }
    private void recibirTls() {
        synchronized (this) {
            if (ingreso == null || udp == null) return;
            JsonNode estado = cliente.tomarSnapshot();
            if (estado != null) udp.aplicarEstadoTls(estado);
            JsonNode evento;
            while ((evento = cliente.tomarEvento()) != null) {
                JsonNode datos = evento.path("payload");
                if (!ingreso.path("room_id").equals(datos.path("room_id"))) continue;
                ultimoEvento = evento.path("type").asText(); eventosRecibidos++;
                if ("room_closed".equals(ultimoEvento)) { ingreso = null; detenerUdp(); break; }
            }
        }
    }

    private SesionCliente(TlsClient cliente, String usuario)
    {
        this.cliente = cliente;
        this.usuario = usuario;
        reloj = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread hilo = new Thread(r, "ping-tls");
            hilo.setDaemon(true);
            return hilo;
        });
    }

    // Se llama desde un hilo de trabajo; nunca desde el hilo grafico.
    public static TlsClient conectar() throws Exception
    {
        String servidor = System.getenv("YAH_SERVIDOR");
        String ruta = System.getenv("YAH_TLS_TRUSTSTORE");
        String clave = System.getenv("YAH_TLS_TRUSTSTORE_PASSWORD");
        if (ruta == null || ruta.isBlank() || clave == null || clave.isEmpty())
            throw new IllegalStateException("Configura el almacen de confianza TLS.");
        char[] password = clave.toCharArray();
        TlsClient cliente;
        try
        {
            cliente = new TlsClient(servidor == null || servidor.isBlank()
                ? "127.0.0.1" : servidor.strip(), Path.of(ruta), password);
        }
        finally { Arrays.fill(password, '\0'); }
        cliente.conectar();
        return cliente;
    }

    // Solo se instala la sesion despues de autenticar correctamente.
    public static void iniciar(TlsClient cliente, String usuario, Stage ventana)
    {
        if (actual != null) throw new IllegalStateException("Ya hay una sesion.");
        SesionCliente sesion = new SesionCliente(cliente, usuario);
        actual = sesion;
        sesion.reloj.scheduleAtFixedRate(() -> {
            try { cliente.ping(); }
            catch (IOException e)
            {
                sesion.reloj.shutdown();
                sesion.detenerUdp();
                try { cliente.close(); } catch (IOException ignorado) { }
                Platform.runLater(() -> {
                    if (actual != sesion) return;
                    actual = null;
                    try { LauncherApp.mostrarVista(ventana, "/views/auth.fxml"); }
                    catch (IOException fallo) { ventana.close(); }
                    if (ventana.isShowing()) {
                        javafx.scene.control.Alert aviso = new javafx.scene.control.Alert(
                            javafx.scene.control.Alert.AlertType.WARNING,
                            "Se perdio la conexion segura. Inicia sesion nuevamente.");
                        aviso.initOwner(ventana);
                        aviso.show();
                    }
                });
            }
        }, 5, 5, TimeUnit.SECONDS);
        sesion.reloj.scheduleWithFixedDelay(sesion::recibirTls, 100, 100, TimeUnit.MILLISECONDS);
    }

    public static String usuario()
    {
        SesionCliente sesion = actual;
        return sesion == null ? null : sesion.usuario;
    }

    private static SesionCliente exigirSesion() throws IOException
    {
        SesionCliente sesion = actual;
        if (sesion == null) throw new IOException("Inicia sesion primero.");
        return sesion;
    }

    // Obtiene el manifest sin enviar credenciales por el canal publico.
    public static JsonNode solicitarManifest(UUID juego, String version) throws IOException
    {
        SesionCliente sesion = exigirSesion();
        JsonNode manifest = sesion.cliente.solicitarManifest(juego, version);
        if (actual != sesion) throw new IOException("La sesion termino.");
        return manifest;
    }

    public static UUID salaActual()
    {
        SesionCliente sesion = actual;
        JsonNode datos = sesion == null ? null : sesion.ingreso;
        return datos == null ? null : UUID.fromString(datos.path("room_id").textValue());
    }

    // El estado inicial se conserva para el futuro adaptador IPC; no se imprime la clave UDP.
    public static JsonNode datosIngreso()
    {
        SesionCliente sesion = actual;
        JsonNode datos = sesion == null ? null : sesion.ingreso;
        return datos == null ? null : datos.deepCopy();
    }

    private static UUID leerId(JsonNode campo) throws IOException
    {
        try {
            UUID id = UUID.fromString(campo.textValue());
            if (id.version() != 4 || !id.toString().equals(campo.textValue())) throw new IllegalArgumentException();
            return id;
        } catch (RuntimeException e) { throw new IOException("UUID de ingreso invalido."); }
    }

    private void validarIngreso(JsonNode datos, UUID juego, String version, UUID sala) throws IOException
    {
        UUID recibida = leerId(datos.path("room_id"));
        if ((sala != null && !sala.equals(recibida)) || !juego.equals(leerId(datos.path("game_id")))
            || !version.equals(datos.path("game_version").textValue())) throw new IOException("Ingreso inconsistente.");
        leerId(datos.path("player_id"));
        JsonNode estado = datos.path("snapshot"), udp = datos.path("udp");
        if (!recibida.equals(leerId(estado.path("room_id"))) || !estado.path("world").isObject()
            || !secuenciaValida(estado.path("seq")) || !secuenciaValida(estado.path("tick")))
            throw new IOException("Estado inicial invalido.");
        leerId(udp.path("channel_id"));
        if (!udp.path("key").isTextual() || !udp.path("key").textValue().matches("[0-9a-f]{64}")
            || !udp.path("port").isIntegralNumber() || !udp.path("port").canConvertToInt() || udp.path("port").intValue() != 5002)
            throw new IOException("Canal UDP invalido.");
    }

    private boolean secuenciaValida(JsonNode numero)
    {
        return numero.isIntegralNumber() && numero.canConvertToLong() && numero.longValue() >= 0
            && numero.longValue() <= 9007199254740991L;
    }

    // Ejecutar fuera del hilo grafico. Solo se permite una sala por sesion.
    public static UUID ingresar(UUID juego, String version, UUID sala) throws IOException
    {
        SesionCliente sesion = exigirSesion();
        synchronized (sesion) {
            if (actual != sesion || sesion.ingreso != null) throw new IOException("Ya hay una sala o la sesion termino.");
            JsonNode datos = sala == null ? sesion.cliente.crearSala(juego, version) : sesion.cliente.unirseSala(sala);
            try { sesion.validarIngreso(datos, juego, version, sala); }
            catch (IOException e) { sesion.cliente.close(); throw e; }
            if (actual != sesion) throw new IOException("La sesion termino.");
            String servidor = System.getenv("YAH_SERVIDOR");
            try {
                sesion.udp = new UdpClient(servidor == null || servidor.isBlank()
                    ? "127.0.0.1" : servidor.strip(), datos);
            } catch (IOException | RuntimeException e) {
                // La sala ya fue creada: cerrar TLS evita dejar una sala fantasma.
                sesion.cliente.close();
                throw new IOException("No se pudo iniciar UDP.", e);
            }
            if (actual != sesion) { sesion.detenerUdp(); throw new IOException("La sesion termino."); }
            sesion.secEvento = 0; sesion.eventosRecibidos = 0; sesion.ultimoEvento = "ninguno";
            sesion.ingreso = datos;
            return leerId(datos.path("room_id"));
        }
    }

    public static void abandonar() throws IOException
    {
        SesionCliente sesion = exigirSesion();
        synchronized (sesion) {
            if (sesion.ingreso == null) return;
            sesion.cliente.abandonarSala(leerId(sesion.ingreso.path("room_id")));
            sesion.ingreso = null;
            sesion.detenerUdp();
        }
    }

    private void detenerUdp() {
        UdpClient anterior = udp;
        udp = null;
        if (anterior != null) anterior.close();
    }

    // Estado para mostrar en JavaFX y para el futuro adaptador IPC.
    public record EstadoUdp(boolean enlazado, boolean activo, long secuencia, long tick, long recibidos, long descartados, long enviados, long tls, long eventos, String ultimoEvento) {}
    public static EstadoUdp estadoUdp() {
        SesionCliente sesion = actual;
        UdpClient canal = sesion == null ? null : sesion.udp;
        if (canal == null) return null;
        JsonNode estado = canal.ultimoEstado();
        return new EstadoUdp(canal.enlazado(), canal.activo(), estado.path("seq").asLong(),
            estado.path("tick").asLong(), canal.recibidos(), canal.descartados(), canal.enviados(), canal.recibidosTls(), sesion.eventosRecibidos, sesion.ultimoEvento);
    }
    public static JsonNode ultimoEstado() {
        SesionCliente sesion = actual;
        UdpClient canal = sesion == null ? null : sesion.udp;
        return canal == null ? null : canal.ultimoEstado();
    }

    // Separa la sesion en el hilo JavaFX y cierra en segundo plano.
    public static CompletableFuture<Void> cerrar()
    {
        SesionCliente sesion = actual;
        actual = null;
        if (sesion == null) return CompletableFuture.completedFuture(null);
        sesion.reloj.shutdown();
        sesion.detenerUdp();
        return CompletableFuture.runAsync(() -> {
            try { sesion.cliente.cerrarSesion(); }
            catch (IOException e) { throw new CompletionException(e); }
        });
    }
}
