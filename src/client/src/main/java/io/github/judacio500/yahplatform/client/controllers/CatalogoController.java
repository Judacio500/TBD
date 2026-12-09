package io.github.judacio500.yahplatform.client.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.geometry.Insets;
import javafx.geometry.Pos;

import java.util.UUID;
import java.util.List;

import io.github.judacio500.yahplatform.client.models.GameSummary;

import javafx.stage.Stage;
import java.io.IOException;
import io.github.judacio500.yahplatform.client.LauncherApp;

public class CatalogoController
{
    // componentes definidos en el archivo FXML
    @FXML private Label nombreUsuario;
    @FXML private Label estadoConexion;
    @FXML private FlowPane contenedorJuegos;

    // se ejecuta automaticamente al cargar el FXML
    @FXML
    private void initialize()
    {
        cargarCatalogo();
    }

    // carga temporalmente los videojuegos de prueba
    private void cargarCatalogo()
    {
        List<GameSummary> juegos = List.of(
            new GameSummary(
                UUID.fromString("00000000-0000-0000-0000-000000000001"),
                "Escape the Maw",
                "1.0.0",
                "Explora el laberinto, resuelve acertijos y derrota al monstruo.",
                1
            )
        );

        mostrarJuegos(juegos);
    }

    // muestra los videojuegos disponibles en el catalogo
    private void mostrarJuegos(List<GameSummary> juegos)
    {
        contenedorJuegos.getChildren().clear();

        for(GameSummary juego : juegos)
        {
            contenedorJuegos.getChildren().add(
                crearTarjeta(juego)
            );
        }
    }

    // crea una tarjeta con la informacion del videojuego
    private VBox crearTarjeta(GameSummary juego)
    {
        VBox tarjeta = new VBox(12);

        tarjeta.setPrefWidth(300);
        tarjeta.setPadding(new Insets(20));
        tarjeta.setAlignment(Pos.CENTER_LEFT);
        tarjeta.getStyleClass().add("tarjeta-juego");

        Label nombre = new Label(juego.getName());
        nombre.getStyleClass().add("nombre-juego");
        nombre.setWrapText(true);

        Label version = new Label(
            "Version: " + juego.getGameVersion()
        );
        version.getStyleClass().add("subtitulo");

        Label descripcion = new Label(
            juego.getDescription()
        );
        descripcion.setWrapText(true);
        descripcion.getStyleClass().add("descripcion-juego");

        Label jugadores = new Label(
            "Jugadores maximos: " + juego.getMaxPlayers()
        );
        jugadores.getStyleClass().add("subtitulo");

        Button seleccionar = new Button("Ver videojuego");
        seleccionar.setMaxWidth(Double.MAX_VALUE);
        seleccionar.getStyleClass().add("boton-principal");

        // ejecuta la seleccion al presionar el boton
        seleccionar.setOnAction(
            evento -> seleccionarJuego(juego)
        );

        tarjeta.getChildren().addAll(
            nombre,
            version,
            descripcion,
            jugadores,
            seleccionar
        );

        return tarjeta;
    }

    
    // abre la pantalla de salas del videojuego seleccionado
    private void seleccionarJuego(GameSummary juego)
    {
        Stage ventana = (Stage)
            estadoConexion.getScene().getWindow();

        try
        {
            // carga la pantalla y obtiene su controlador
            SalasController controlador = LauncherApp.mostrarVista(
                ventana, "/views/salas.fxml"
            );

            // envia los datos del videojuego seleccionado
            controlador.setJuego(juego);
        }
        catch(IOException e)
        {
            estadoConexion.setText(
                "No se pudo cargar la pantalla de salas."
            );
        }
    }


    // solicita actualizar el catalogo
    @FXML
    private void actualizarCatalogo()
    {
        cargarCatalogo();

        estadoConexion.setText(
            "Catalogo de prueba actualizado. Servidor no conectado."
        );
    }

    // solicita cerrar la sesion
    // regresa a la pantalla de inicio de sesion
    @FXML
    private void cerrarSesion()
    {
        Stage ventana = (Stage)
            estadoConexion.getScene().getWindow();

        try
        {
            LauncherApp.mostrarVista(
                ventana, "/views/auth.fxml"
            );
        }
        catch(IOException e)
        {
            estadoConexion.setText(
                "No se pudo cargar el inicio de sesion."
            );
        }
    }
}
