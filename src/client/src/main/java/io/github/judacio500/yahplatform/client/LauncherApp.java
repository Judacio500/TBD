package io.github.judacio500.yahplatform.client;

import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;

import java.io.IOException;

public class LauncherApp extends Application
{
    // inicia la aplicacion JavaFX
    @Override
    public void start(Stage ventana) throws IOException
    {
        ventana.setTitle("YAH Platform");

        ventana.setMinWidth(500);
        ventana.setMinHeight(550);

        // permite probar el catalogo sin autenticacion
        boolean modoPrueba = "1".equals(
            System.getenv("YAH_CATALOGO_PRUEBA")
        );

        if(modoPrueba)
        {
            mostrarVista(ventana, "/views/catalogo.fxml");
        }
        else
        {
            mostrarVista(ventana, "/views/auth.fxml");
        }

        ventana.show();
    }
    
    // carga y cambia las pantallas de la aplicacion
    public static <T> T mostrarVista(Stage ventana, String ruta)
        throws IOException
    {
        FXMLLoader cargador = new FXMLLoader(
            LauncherApp.class.getResource(ruta)
        );

        Parent raiz = cargador.load();

        // crea la escena si todavia no existe
        if(ventana.getScene() == null)
        {
            Scene escena = new Scene(raiz, 900, 600);

            escena.getStylesheets().add(
                LauncherApp.class.getResource(
                    "/css/estilos.css"
                ).toExternalForm()
            );

            ventana.setScene(escena);
        }
        else
        {
            // cambia el contenido de la ventana actual
            ventana.getScene().setRoot(raiz);
        }

        // devuelve el controlador de la pantalla cargada
        return cargador.getController();
    }

    // punto de entrada de la aplicacion
    public static void main(String[] args)
    {
        launch(args);
    }
}
