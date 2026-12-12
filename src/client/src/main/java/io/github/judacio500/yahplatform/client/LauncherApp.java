package io.github.judacio500.yahplatform.client;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import io.github.judacio500.yahplatform.client.network.SesionCliente;
import java.io.IOException;

public class LauncherApp extends Application
{
    private boolean closing;

    @Override
    public void start(Stage ventana) throws IOException
    {
        ventana.setTitle("YAH Platform");
        ventana.setMinWidth(500);
        ventana.setMinHeight(550);
        boolean modoPrueba = "1".equals(System.getenv("YAH_CATALOGO_PRUEBA"));
        mostrarVista(ventana, modoPrueba ? "/views/catalogo.fxml" : "/views/auth.fxml");
        // Keep JavaFX alive until the background logout closes the graphical child.
        ventana.setOnCloseRequest(event -> {
            event.consume();
            if(closing) return;
            closing = true;
            ventana.getScene().getRoot().setDisable(true);
            SesionCliente.cerrar().whenComplete((result, failure) -> Platform.runLater(ventana::hide));
        });
        ventana.show();
    }

    public static <T> T mostrarVista(Stage ventana, String ruta) throws IOException
    {
        FXMLLoader cargador = new FXMLLoader(LauncherApp.class.getResource(ruta));
        Parent raiz = cargador.load();
        if(ventana.getScene() == null)
        {
            Scene escena = new Scene(raiz, 900, 600);
            escena.getStylesheets().add(LauncherApp.class.getResource("/css/estilos.css").toExternalForm());
            ventana.setScene(escena);
        }
        else { ventana.getScene().setRoot(raiz); }
        return cargador.getController();
    }

    public static void main(String[] args) { launch(args); }
}
