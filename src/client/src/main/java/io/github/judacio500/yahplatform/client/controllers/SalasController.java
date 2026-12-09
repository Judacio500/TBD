package io.github.judacio500.yahplatform.client.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.stage.Stage;

import java.io.IOException;

import io.github.judacio500.yahplatform.client.LauncherApp;
import io.github.judacio500.yahplatform.client.models.GameSummary;
import io.github.judacio500.yahplatform.client.models.RoomSummary;

public class SalasController
{
    // componentes definidos en el archivo FXML
    @FXML private Label nombreJuego;
    @FXML private Label versionJuego;
    @FXML private Label descripcionJuego;
    @FXML private Label estadoConexion;

    // tabla y columnas de las salas
    @FXML private TableView<RoomSummary> tablaSalas;

    @FXML private TableColumn<RoomSummary, String> columnaSala;
    @FXML private TableColumn<RoomSummary, String> columnaVersion;
    @FXML private TableColumn<RoomSummary, String> columnaJugadores;
    @FXML private TableColumn<RoomSummary, String> columnaEstado;

    // almacena el videojuego seleccionado
    private GameSummary juegoSeleccionado;

    // configura las columnas de la tabla
    @FXML
    private void initialize()
    {
        columnaSala.setCellValueFactory(
            dato -> new ReadOnlyStringWrapper(
                dato.getValue().getRoomId().toString()
            )
        );

        columnaVersion.setCellValueFactory(
            dato -> new ReadOnlyStringWrapper(
                dato.getValue().getGameVersion()
            )
        );

        columnaJugadores.setCellValueFactory(
            dato -> new ReadOnlyStringWrapper(
                dato.getValue().getPlayers()
                + " / "
                + dato.getValue().getMaxPlayers()
            )
        );

        columnaEstado.setCellValueFactory(
            dato -> new ReadOnlyStringWrapper(
                dato.getValue().getStatus()
            )
        );
    }

    // recibe el videojuego seleccionado desde el catalogo
    public void setJuego(GameSummary juego)
    {
        juegoSeleccionado = juego;

        nombreJuego.setText(juego.getName());

        versionJuego.setText(
            "Version: " + juego.getGameVersion()
        );

        descripcionJuego.setText(
            juego.getDescription()
        );

        cargarSalas();
    }

    // prepara la tabla de salas disponibles
    private void cargarSalas()
    {
        tablaSalas.getItems().clear();

        estadoConexion.setText(
            "Servidor no conectado."
        );
    }

    // solicita actualizar la lista de salas
    @FXML
    private void actualizarSalas()
    {
        cargarSalas();

        estadoConexion.setText(
            "Consulta de salas pendiente de conexion TCP."
        );
    }

    // solicita crear una sala para el videojuego
    @FXML
    private void crearSala()
    {
        if(juegoSeleccionado == null)
        {
            estadoConexion.setText(
                "No hay un videojuego seleccionado."
            );
            return;
        }

        estadoConexion.setText(
            "Creacion de sala pendiente de conexion TLS."
        );
    }

    // solicita unirse a la sala seleccionada
    @FXML
    private void unirseSala()
    {
        RoomSummary sala = tablaSalas
            .getSelectionModel()
            .getSelectedItem();

        if(sala == null)
        {
            estadoConexion.setText(
                "Primero debes seleccionar una sala."
            );
            return;
        }

        if(sala.getPlayers() >= sala.getMaxPlayers())
        {
            estadoConexion.setText(
                "La sala se encuentra llena."
            );
            return;
        }

        estadoConexion.setText(
            "Ingreso a sala pendiente de conexion TLS."
        );
    }

    // regresa a la pantalla del catalogo
    @FXML
    private void volverCatalogo()
    {
        Stage ventana = (Stage)
            estadoConexion.getScene().getWindow();

        try
        {
            LauncherApp.mostrarVista(
                ventana, "/views/catalogo.fxml"
            );
        }
        catch(IOException e)
        {
            estadoConexion.setText(
                "No se pudo cargar el catalogo."
            );
        }
    }
}
