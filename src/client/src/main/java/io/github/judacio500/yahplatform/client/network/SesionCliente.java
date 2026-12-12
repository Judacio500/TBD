package io.github.judacio500.yahplatform.client.network;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.concurrent.*;
import javafx.application.Platform;
import javafx.stage.Stage;
import io.github.judacio500.yahplatform.client.LauncherApp;
import io.github.judacio500.yahplatform.sdk.ViewConfig;
import io.github.judacio500.yahplatform.sdk.ViewProcess;

// The authenticated TLS connection is shared between launcher screens.
public final class SesionCliente
{
    private static volatile SesionCliente actual;
    private final TlsClient cliente;
    private final String usuario;
    private final Stage ventana;
    private final ScheduledExecutorService reloj;
    private volatile JsonNode ingreso;
    private volatile UdpClient udp;
    private volatile ViewProcess view;
    private long secEvento;
    private long lastViewSeq;
    private volatile long eventosRecibidos;
    private volatile String ultimoEvento = "ninguno";
    private final ObjectMapper mapper = new ObjectMapper();

    // Retain the existing diagnostic API; native inputs take precedence during gameplay.
    public static void controles(int x, int y)
    {
        SesionCliente s = actual;
        UdpClient canal = s == null ? null : s.udp;
        if(canal != null && s.view == null) canal.controles(s.mapper.createObjectNode().put("move_x", x).put("move_y", y));
    }

    public static void eventoPrueba() throws IOException
    {
        SesionCliente s = exigirSesion();
        synchronized(s)
        {
            if(s.ingreso == null) throw new IOException("No hay sala.");
            if(s.view == null) s.cliente.enviarEvento(leerId(s.ingreso.path("room_id")), s.secEvento++, s.mapper.createObjectNode().put("jump", true));
        }
    }

    private SesionCliente(TlsClient cliente, String usuario, Stage ventana)
    {
        this.cliente = cliente;
        this.usuario = usuario;
        this.ventana = ventana;
        reloj = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread hilo = new Thread(r, "game-client-pump");
            hilo.setDaemon(true);
            return hilo;
        });
    }

    public static TlsClient conectar() throws Exception
    {
        String servidor = System.getenv("YAH_SERVIDOR");
        String ruta = System.getenv("YAH_TLS_TRUSTSTORE");
        String clave = System.getenv("YAH_TLS_TRUSTSTORE_PASSWORD");
        if(ruta == null || ruta.isBlank() || clave == null || clave.isEmpty()) throw new IllegalStateException("Configura el almacen de confianza TLS.");
        char[] password = clave.toCharArray();
        TlsClient cliente;
        try
        {
            cliente = new TlsClient(servidor == null || servidor.isBlank() ? "127.0.0.1" : servidor.strip(), Path.of(ruta), password);
        }
        finally { Arrays.fill(password, '\0'); }
        cliente.conectar();
        return cliente;
    }

    public static synchronized void iniciar(TlsClient cliente, String usuario, Stage ventana)
    {
        if(actual != null) throw new IllegalStateException("Ya hay una sesion.");
        SesionCliente sesion = new SesionCliente(cliente, usuario, ventana);
        actual = sesion;
        sesion.reloj.scheduleWithFixedDelay(sesion::ping, 5, 5, TimeUnit.SECONDS);
        sesion.reloj.scheduleWithFixedDelay(sesion::recibirTls, 50, 50, TimeUnit.MILLISECONDS);
    }

    private void ping()
    {
        synchronized(this)
        {
            if(actual != this) return;
            try { cliente.ping(); }
            catch(IOException | RuntimeException e) { falloConexion(); }
        }
    }

    // All room transitions and native-process operations are serialized on this session.
    private void recibirTls()
    {
        synchronized(this)
        {
            if(actual != this) return;
            try
            {
                if(ingreso == null || udp == null)
                {
                    limpiarBuzones();
                    return;
                }
                JsonNode estado = cliente.tomarSnapshot();
                if(estado != null) udp.aplicarEstadoTls(estado);
                JsonNode evento;
                while((evento = cliente.tomarEvento()) != null)
                {
                    String tipo = evento.path("type").asText();
                    JsonNode datos = evento.path("payload");
                    if("error".equals(tipo)) throw new IOException("Error asincrono TLS.");
                    if("room_closed".equals(tipo))
                    {
                        if(!ingreso.path("room_id").equals(datos.path("room_id"))) continue;
                        ultimoEvento = tipo;
                        eventosRecibidos++;
                        cerrarSalaLocal();
                        return;
                    }
                    if(!"game_event".equals(tipo) && !"game_over".equals(tipo)) continue;
                    // C03 public C01 events do not require room_id. The authenticated TLS
                    // connection has one admitted room; any explicit room_id must match.
                    if(datos.has("room_id") && !ingreso.path("room_id").equals(datos.path("room_id"))) continue;
                    ultimoEvento = tipo;
                    eventosRecibidos++;
                    if(view != null && view.isRunning()) view.publishEvent(tipo, datos);
                }
                if(view == null || !view.isRunning() || !view.isAlive())
                {
                    salirDeSala();
                    return;
                }
                JsonNode ultimo = udp.ultimoEstado();
                long seq = ultimo.path("seq").asLong();
                if(seq > lastViewSeq && view.publishSnapshot(ultimo)) lastViewSeq = seq;
                ViewProcess.Input state = view.pollState();
                if(state != null) udp.controles(state.controls());
                // Bound per-pump work so snapshots and keepalive are not starved by events.
                for(int i = 0; i < 8; i++)
                {
                    ViewProcess.Input input = view.pollEvent();
                    if(input == null) break;
                    try { cliente.enviarEvento(leerId(ingreso.path("room_id")), secEvento++, input.controls()); }
                    catch(TlsClient.RechazoServidor e)
                    {
                        // An event may race game_over; do not replay a discrete input.
                        ultimoEvento = "input_rejected";
                    }
                }
            }
            catch(IOException e) { falloConexion(); }
            catch(RuntimeException e)
            {
                // A faulty renderer must not silently cancel the periodic task.
                System.err.println("Native view failed: " + e.getClass().getSimpleName());
                try { salirDeSala(); }
                catch(IOException | RuntimeException failure) { falloConexion(); }
            }
        }
    }

    private void falloConexion()
    {
        synchronized(SesionCliente.class)
        {
            if(actual != this) return;
            actual = null;
        }
        reloj.shutdown();
        cerrarSalaLocal();
        try { cliente.close(); } catch(IOException ignored) { }
        Platform.runLater(() -> {
            if(actual != null || !ventana.isShowing()) return;
            try { LauncherApp.mostrarVista(ventana, "/views/auth.fxml"); }
            catch(IOException e) { ventana.close(); }
            if(ventana.isShowing())
            {
                javafx.scene.control.Alert aviso = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.WARNING, "Se perdio la conexion segura. Inicia sesion nuevamente.");
                aviso.initOwner(ventana);
                aviso.show();
            }
        });
    }

    public static String usuario()
    {
        SesionCliente sesion = actual;
        return sesion == null ? null : sesion.usuario;
    }

    private static SesionCliente exigirSesion() throws IOException
    {
        SesionCliente sesion = actual;
        if(sesion == null) throw new IOException("Inicia sesion primero.");
        return sesion;
    }

    public static JsonNode solicitarManifest(UUID juego, String version) throws IOException
    {
        SesionCliente sesion = exigirSesion();
        synchronized(sesion)
        {
            if(actual != sesion) throw new IOException("La sesion termino.");
            JsonNode manifest = sesion.cliente.solicitarManifest(juego, version);
            if(actual != sesion) throw new IOException("La sesion termino.");
            return manifest;
        }
    }

    public static UUID salaActual()
    {
        SesionCliente sesion = actual;
        JsonNode datos = sesion == null ? null : sesion.ingreso;
        return datos == null ? null : UUID.fromString(datos.path("room_id").textValue());
    }

    public static JsonNode datosIngreso()
    {
        SesionCliente sesion = actual;
        JsonNode datos = sesion == null ? null : sesion.ingreso;
        return datos == null ? null : datos.deepCopy();
    }

    private static UUID leerId(JsonNode campo) throws IOException
    {
        try
        {
            UUID id = UUID.fromString(campo.textValue());
            if(id.version() != 4 || !id.toString().equals(campo.textValue())) throw new IllegalArgumentException();
            return id;
        }
        catch(RuntimeException e) { throw new IOException("UUID de ingreso invalido."); }
    }

    private void validarIngreso(JsonNode datos, UUID juego, String version, UUID sala) throws IOException
    {
        UUID recibida = leerId(datos.path("room_id"));
        if((sala != null && !sala.equals(recibida)) || !juego.equals(leerId(datos.path("game_id"))) || !version.equals(datos.path("game_version").textValue())) throw new IOException("Ingreso inconsistente.");
        leerId(datos.path("player_id"));
        JsonNode estado = datos.path("snapshot"), canal = datos.path("udp");
        if(!recibida.equals(leerId(estado.path("room_id"))) || !estado.path("world").isObject() || !secuenciaValida(estado.path("seq")) || !secuenciaValida(estado.path("tick"))) throw new IOException("Estado inicial invalido.");
        leerId(canal.path("channel_id"));
        if(!canal.path("key").isTextual() || !canal.path("key").textValue().matches("[0-9a-f]{64}") || !canal.path("port").isIntegralNumber() || !canal.path("port").canConvertToInt() || canal.path("port").intValue() != 5002) throw new IOException("Canal UDP invalido.");
    }

    private boolean secuenciaValida(JsonNode numero)
    {
        return numero.isIntegralNumber() && numero.canConvertToLong() && numero.longValue() >= 0 && numero.longValue() <= 9007199254740991L;
    }

    private static Path packagesRoot()
    {
        String base = System.getenv("YAH_PAQUETES");
        if(base == null || base.isBlank()) base = System.getenv("YAH_PACKAGES_ROOT");
        return Path.of(base == null || base.isBlank() ? "packages" : base);
    }

    public static PaqueteJuego.Verificado verificarPaquete(UUID juego, String version) throws IOException
    {
        SesionCliente sesion = exigirSesion();
        synchronized(sesion)
        {
            if(actual != sesion) throw new IOException("La sesion termino.");
            return PaqueteJuego.verificar(packagesRoot(), juego, version, sesion.cliente.solicitarManifest(juego, version));
        }
    }

    // Verify the local package before admission, then initialize C02 using only public state.
    public static UUID ingresar(UUID juego, String version, UUID sala) throws IOException
    {
        SesionCliente sesion = exigirSesion();
        synchronized(sesion)
        {
            if(actual != sesion || sesion.ingreso != null) throw new IOException("Ya hay una sala o la sesion termino.");
            PaqueteJuego.Verificado paquete = verificarPaquete(juego, version);
            sesion.limpiarBuzones();
            JsonNode datos = sala == null ? sesion.cliente.crearSala(juego, version) : sesion.cliente.unirseSala(sala);
            try { sesion.validarIngreso(datos, juego, version, sala); }
            catch(IOException e) { sesion.falloConexion(); throw e; }
            sesion.ingreso = datos;
            try
            {
                if(actual != sesion) throw new IOException("La sesion termino.");
                String servidor = System.getenv("YAH_SERVIDOR");
                sesion.udp = new UdpClient(servidor == null || servidor.isBlank() ? "127.0.0.1" : servidor.strip(), datos);
                sesion.secEvento = 0;
                sesion.eventosRecibidos = 0;
                sesion.ultimoEvento = "ninguno";
                sesion.lastViewSeq = datos.path("snapshot").path("seq").longValue();
                sesion.view = ViewProcess.start(paquete.ejecutable(), paquete.raiz(), ViewConfig.fromJoined(datos));
                if(actual != sesion || !sesion.view.isRunning()) throw new IOException("El cliente grafico termino durante el inicio.");
                return leerId(datos.path("room_id"));
            }
            catch(IOException | RuntimeException e)
            {
                try { sesion.salirDeSala(); }
                catch(IOException | RuntimeException failure) { sesion.falloConexion(); }
                throw new IOException("No se pudo iniciar el cliente grafico. Verifica el paquete y las DLL.", e);
            }
        }
    }

    public static void abandonar() throws IOException
    {
        SesionCliente sesion = exigirSesion();
        synchronized(sesion)
        {
            try { sesion.salirDeSala(); }
            catch(IOException | RuntimeException e) { sesion.falloConexion(); throw new IOException("Salida no confirmada.", e); }
        }
    }

    private void salirDeSala() throws IOException
    {
        JsonNode anterior = ingreso;
        // Stop UDP inputs before the leave request. Always detach and close the view.
        detenerUdp();
        try
        {
            if(anterior != null) cliente.abandonarSala(leerId(anterior.path("room_id")));
        }
        finally { cerrarSalaLocal(); }
    }

    private void limpiarBuzones()
    {
        cliente.tomarSnapshot();
        while(cliente.tomarEvento() != null) { }
    }

    private void detenerUdp()
    {
        UdpClient anterior = udp;
        udp = null;
        if(anterior != null) anterior.close();
    }

    private void cerrarSalaLocal()
    {
        ingreso = null;
        detenerUdp();
        ViewProcess anterior = view;
        view = null;
        if(anterior != null) anterior.close();
        limpiarBuzones();
    }

    public record EstadoUdp(boolean enlazado, boolean activo, long secuencia, long tick, long recibidos, long descartados, long enviados, long tls, long eventos, String ultimoEvento) {}

    public static EstadoUdp estadoUdp()
    {
        SesionCliente sesion = actual;
        UdpClient canal = sesion == null ? null : sesion.udp;
        if(canal == null) return null;
        JsonNode estado = canal.ultimoEstado();
        return new EstadoUdp(canal.enlazado(), canal.activo(), estado.path("seq").asLong(), estado.path("tick").asLong(), canal.recibidos(), canal.descartados(), canal.enviados(), canal.recibidosTls(), sesion.eventosRecibidos, sesion.ultimoEvento);
    }

    public static JsonNode ultimoEstado()
    {
        SesionCliente sesion = actual;
        UdpClient canal = sesion == null ? null : sesion.udp;
        return canal == null ? null : canal.ultimoEstado();
    }

    public static synchronized CompletableFuture<Void> cerrar()
    {
        SesionCliente sesion = actual;
        actual = null;
        if(sesion == null) return CompletableFuture.completedFuture(null);
        sesion.reloj.shutdown();
        return CompletableFuture.runAsync(() -> {
            synchronized(sesion)
            {
                sesion.cerrarSalaLocal();
                try { sesion.cliente.cerrarSesion(); }
                catch(IOException e) { throw new CompletionException(e); }
            }
        });
    }
}
