package io.github.judacio500.yahplatform.client.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.concurrent.Task;
import javafx.application.Platform;
import io.github.judacio500.yahplatform.client.network.SesionCliente;
import javafx.stage.Stage;

import java.util.UUID;
import java.util.List;
import java.util.ArrayList;
import java.io.IOException;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.judacio500.yahplatform.client.models.GameSummary;
import io.github.judacio500.yahplatform.client.network.TcpClient;
import io.github.judacio500.yahplatform.client.LauncherApp;

public class CatalogoController
{
    @FXML private Label nombreUsuario;
    @FXML private Label estadoConexion;
    @FXML private FlowPane contenedorJuegos;

    private boolean cargando = false;
    private boolean cerrando = false;

    @FXML
    private void initialize()
    {
        String usuario = SesionCliente.usuario();
        nombreUsuario.setText(usuario == null ? "Modo de prueba" : usuario);
        cargarCatalogo();
    }

    // Usa el servidor configurado o localhost para las pruebas locales.
    private String obtenerServidor()
    {
        String servidor = System.getenv("YAH_SERVIDOR");
        return servidor == null || servidor.isBlank()
            ? "127.0.0.1" : servidor.strip();
    }

    // Convierte la respuesta JSON en los modelos utilizados por la interfaz.
    private List<GameSummary> convertirJuegos(JsonNode datos) throws IOException
    {
        List<GameSummary> juegos = new ArrayList<>();

        for (JsonNode dato : datos)
        {
            JsonNode id = dato.path("game_id");
            JsonNode nombre = dato.path("name");
            JsonNode version = dato.path("game_version");
            JsonNode descripcion = dato.path("description");
            JsonNode maximo = dato.path("max_players");

            if (!dato.isObject() || !id.isTextual()
                || !nombre.isTextual() || !version.isTextual()
                || !descripcion.isTextual() || !maximo.isIntegralNumber()
                || !maximo.canConvertToInt() || maximo.intValue() <= 0)
                throw new IOException("Datos de videojuego invalidos.");

            UUID gameId;
            try
            {
                gameId = UUID.fromString(id.textValue());
            }
            catch (IllegalArgumentException e)
            {
                throw new IOException("Identificador de videojuego invalido.", e);
            }

            if (gameId.version() != 4 || !gameId.toString().equals(id.textValue()))
                throw new IOException("Identificador de videojuego invalido.");

            juegos.add(new GameSummary(gameId, nombre.textValue(),
                version.textValue(), descripcion.textValue(), maximo.intValue()));
        }
        return juegos;
    }

    // Ejecuta la consulta fuera del hilo grafico para no congelar JavaFX.
    private void cargarCatalogo()
    {
        if (cargando || cerrando) return;
        cargando = true;
        contenedorJuegos.getChildren().clear();
        estadoConexion.setText("Consultando catalogo...");
        String servidor = obtenerServidor();

        Task<List<GameSummary>> tarea = new Task<>()
        {
            @Override
            protected List<GameSummary> call() throws IOException
            {
                TcpClient cliente = new TcpClient(servidor);
                return convertirJuegos(cliente.listarJuegos());
            }
        };

        // JavaFX ejecuta estos manejadores en el hilo de la interfaz.
        tarea.setOnSucceeded(evento -> {
            cargando = false;
            if (cerrando) return;
            List<GameSummary> juegos = tarea.getValue();
            mostrarJuegos(juegos);
            estadoConexion.setText(juegos.isEmpty()
                ? "Catalogo recibido. No hay videojuegos publicados."
                : "Catalogo recibido: " + juegos.size() + " videojuego(s).");
        });

        tarea.setOnFailed(evento -> {
            cargando = false;
            if (cerrando) return;
            contenedorJuegos.getChildren().clear();
            estadoConexion.setText("No se pudo consultar el catalogo. Verifica el servidor TCP.");
        });

        Thread hilo = new Thread(tarea, "catalogo-tcp");
        hilo.setDaemon(true);
        hilo.start();
    }

    private void mostrarJuegos(List<GameSummary> juegos)
    {
        contenedorJuegos.getChildren().clear();
        for (GameSummary juego : juegos)
            contenedorJuegos.getChildren().add(crearTarjeta(juego));
    }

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

        Label version = new Label("Version: " + juego.getGameVersion());
        version.getStyleClass().add("subtitulo");

        Label descripcion = new Label(juego.getDescription());
        descripcion.setWrapText(true);
        descripcion.getStyleClass().add("descripcion-juego");

        Label jugadores = new Label("Jugadores maximos: " + juego.getMaxPlayers());
        jugadores.getStyleClass().add("subtitulo");

        Button seleccionar = new Button("Ver videojuego");
        seleccionar.setMaxWidth(Double.MAX_VALUE);
        seleccionar.getStyleClass().add("boton-principal");
        seleccionar.setOnAction(evento -> seleccionarJuego(juego));

        tarjeta.getChildren().addAll(nombre, version, descripcion, jugadores, seleccionar);
        return tarjeta;
    }

    private void seleccionarJuego(GameSummary juego)
    {
        if (cerrando) return;
        Stage ventana = (Stage) estadoConexion.getScene().getWindow();
        try
        {
            SalasController controlador = LauncherApp.mostrarVista(ventana, "/views/salas.fxml");
            controlador.setJuego(juego);
        }
        catch (IOException e)
        {
            estadoConexion.setText("No se pudo cargar la pantalla de salas.");
        }
    }

    @FXML
    private void actualizarCatalogo()
    {
        cargarCatalogo();
    }

    @FXML
    private void cerrarSesion()
    {
        if (cerrando) return;
        cerrando = true;
        Stage ventana = (Stage) estadoConexion.getScene().getWindow();
        estadoConexion.setText("Cerrando sesion...");
        contenedorJuegos.getChildren().clear();
        SesionCliente.cerrar().whenComplete((resultado, error) -> Platform.runLater(() -> {
            if (!ventana.isShowing()) return;
            try { LauncherApp.mostrarVista(ventana, "/views/auth.fxml"); }
            catch (IOException e) {
                cerrando = false;
                estadoConexion.setText("No se pudo abrir el inicio de sesion.");
            }
            if (error != null) {
                Alert aviso = new Alert(Alert.AlertType.WARNING,
                    "Conexion local cerrada; el servidor no confirmo el cierre de sesion.");
                aviso.initOwner(ventana);
                aviso.show();
            }
        }));
    }
}
