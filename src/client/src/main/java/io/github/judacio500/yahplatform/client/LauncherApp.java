

package io.github.judacio500.yahplatform.client;

import javafx.application.Application; // permite iniciar la aplicacion JavaFX
import javafx.fxml.FXMLLoader; // permite cargar los archivos FXML
import javafx.scene.Parent; // representa el contenedor raiz de la interfaz
import javafx.scene.Scene; // contiene los elementos graficos
import javafx.stage.Stage; // permite gestionar la ventana principal

import java.io.IOException; // permite manejar errores de entrada y salida

public class LauncherApp extends Application
{
    // inicia la ventana principal de la aplicacion
    @Override
    public void start(Stage ventana) throws IOException
    {
        // carga el archivo que contiene el diseno del formulario
        FXMLLoader cargador = new FXMLLoader(
            getClass().getResource("/views/auth.fxml")
        );

        // obtiene el contenedor principal del archivo FXML
        Parent raiz = cargador.load();

        // crea la escena con sus dimensiones iniciales
        Scene escena = new Scene(raiz, 900, 600);

        // carga los estilos visuales definidos en CSS
        escena.getStylesheets().add(
            getClass().getResource("/css/estilos.css")
                .toExternalForm()
        );

        // establece las propiedades de la ventana
        ventana.setTitle("YAH Platform");
        ventana.setScene(escena);
        ventana.setMinWidth(500);
        ventana.setMinHeight(550);

        // muestra la ventana en pantalla
        ventana.show();
    }

    // punto de entrada de la aplicacion
    public static void main(String[] args)
    {
        launch(args);
    }
}
