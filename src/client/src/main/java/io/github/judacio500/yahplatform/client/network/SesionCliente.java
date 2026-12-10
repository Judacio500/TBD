package io.github.judacio500.yahplatform.client.network;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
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
    }

    public static String usuario()
    {
        SesionCliente sesion = actual;
        return sesion == null ? null : sesion.usuario;
    }

    // Separa la sesion en el hilo JavaFX y cierra en segundo plano.
    public static CompletableFuture<Void> cerrar()
    {
        SesionCliente sesion = actual;
        actual = null;
        if (sesion == null) return CompletableFuture.completedFuture(null);
        sesion.reloj.shutdown();
        return CompletableFuture.runAsync(() -> {
            try { sesion.cliente.cerrarSesion(); }
            catch (IOException e) { throw new CompletionException(e); }
        });
    }
}
