
package io.github.judacio500.yahplatform.client;

import javafx.application.Application; //Importa la clase principal de JavaFX, que permite iniciar una aplicación gráfica y gestionar su ciclo de vida.
import javafx.geometry.Pos; //Permite establecer la posición y alineación de los elementos gráficos
import javafx.scene.Scene; //Permite crear una escena que contiene todos los elementos gráficos que se mostrarán dentro de la ventana, como botones, textos y formularios
import javafx.scene.control.*; //Permite utilizar las clases de controles gráficos de JavaFX, Label, Button, TextField y PasswordField
import javafx.scene.layout.VBox; // Permite organizar los elementos gráficos verticalmente, colocando uno debajo del otro y estableciendo una separación entre ellos
import javafx.stage.Stage; //Permite gestionar la ventana de la aplicación, establecer su título, tamaño, contenido y mostrarla en pantalla.

public class LauncherApp extends Application
{
    // crea la ventana principal 
    @Override
    public void start(Stage ventana)
    {
        Label titulo = new Label("YAH PLATFORM");

        titulo.setStyle(
            "-fx-font-size: 32px;" +
            "-fx-font-weight: bold;" +
            "-fx-text-fill: white;"
        );

        Label subtitulo = new Label(
            "Tu próxima aventura comienza aquí"
        );

        subtitulo.setStyle("-fx-text-fill: #94a3b8;");

        Label encabezado = new Label("Iniciar sesión");

        encabezado.setStyle(
            "-fx-font-size: 22px;" +
            "-fx-text-fill: white;"
        );

        // campos del formulario 
        TextField usuario = new TextField();
        usuario.setPromptText("Nombre de usuario");

        PasswordField contrasena = new PasswordField();
        contrasena.setPromptText("Contraseña");

        // botones de la interfaz 
        Button iniciar = new Button("Iniciar sesión");
        iniciar.setMaxWidth(Double.MAX_VALUE);

        iniciar.setStyle(
            "-fx-background-color: #365fd1;" +
            "-fx-text-fill: white;" +
            "-fx-padding: 12px;" +
            "-fx-cursor: hand;"
        );

        Button registro = new Button("Crear una cuenta");
        registro.setMaxWidth(Double.MAX_VALUE);

        Label mensaje = new Label("Servidor no conectado");
        mensaje.setStyle("-fx-text-fill: #fbbf24;");
        mensaje.setWrapText(true);

        // valida los campos del formulario 
        iniciar.setOnAction(evento ->
        {
            if(usuario.getText().isBlank()
                || contrasena.getText().isEmpty())
            {
                mensaje.setText("Completa todos los campos.");
            }
            else
            {
                mensaje.setText(
                    "Conexión TLS pendiente de implementar."
                );
            }

            contrasena.clear();
        });

        registro.setOnAction(evento ->
        {
            mensaje.setText("Registro pendiente.");
        });

        // organiza los elementos de la ventana 
        VBox formulario = new VBox(16,
            titulo,
            subtitulo,
            encabezado,
            usuario,
            contrasena,
            iniciar,
            registro,
            mensaje
        );

        formulario.setAlignment(Pos.CENTER);
        formulario.setMaxWidth(350);

        VBox fondo = new VBox(formulario);

        fondo.setAlignment(Pos.CENTER);
        fondo.setStyle("-fx-background-color: #111827;");

        // configura la escena 
        Scene escena = new Scene(fondo, 900, 600);

        ventana.setTitle("YAH Platform");
        ventana.setScene(escena);
        ventana.setMinWidth(500);
        ventana.setMinHeight(500);
        ventana.show();
    }

    // inicia la aplicacion
    public static void main(String[] args)
    {
        launch(args);
    }
}
