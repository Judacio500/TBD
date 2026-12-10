package io.github.judacio500.yahplatform.client.controllers;

import javafx.fxml.FXML;
import javafx.animation.Timeline;
import javafx.animation.KeyFrame;
import javafx.util.Duration;
import javafx.scene.control.*;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.concurrent.Task;
import javafx.stage.Stage;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.HashSet;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.judacio500.yahplatform.client.LauncherApp;
import io.github.judacio500.yahplatform.client.models.GameSummary;
import io.github.judacio500.yahplatform.client.models.RoomSummary;
import io.github.judacio500.yahplatform.client.network.TcpClient;
import io.github.judacio500.yahplatform.client.network.TlsClient;
import io.github.judacio500.yahplatform.client.network.SesionCliente;

public class SalasController
{
    @FXML private Label nombreJuego;
    @FXML private Label versionJuego;
    @FXML private Label descripcionJuego;
    @FXML private Label estadoConexion;
    @FXML private TableView<RoomSummary> tablaSalas;
    @FXML private TableColumn<RoomSummary, String> columnaSala;
    @FXML private TableColumn<RoomSummary, String> columnaVersion;
    @FXML private TableColumn<RoomSummary, String> columnaJugadores;
    @FXML private TableColumn<RoomSummary, String> columnaEstado;

    private GameSummary juegoSeleccionado;
    private Task<List<RoomSummary>> consultaActual;
    private boolean operando;
    private Timeline relojUdp;

    // Configura las columnas de la tabla.
    @FXML
    private void initialize()
    {
        estadoConexion.sceneProperty().addListener((obs, anterior, nueva) -> {
            if (nueva == null) detenerIndicador();
        });
        columnaSala.setCellValueFactory(dato -> new ReadOnlyStringWrapper(
            dato.getValue().getRoomId().toString()));
        columnaVersion.setCellValueFactory(dato -> new ReadOnlyStringWrapper(
            dato.getValue().getGameVersion()));
        columnaJugadores.setCellValueFactory(dato -> new ReadOnlyStringWrapper(
            dato.getValue().getPlayers() + " / " + dato.getValue().getMaxPlayers()));
        columnaEstado.setCellValueFactory(dato -> new ReadOnlyStringWrapper(
            dato.getValue().getStatus()));
    }

    // Recibe el videojuego elegido en el catalogo.
    public void setJuego(GameSummary juego)
    {
        if (consultaActual != null)
        {
            Task<List<RoomSummary>> anterior = consultaActual;
            consultaActual = null;
            anterior.cancel();
        }
        juegoSeleccionado = juego;
        nombreJuego.setText(juego.getName());
        versionJuego.setText("Version: " + juego.getGameVersion());
        descripcionJuego.setText(juego.getDescription());
        cargarSalas();
    }

    private String obtenerServidor()
    {
        String servidor = System.getenv("YAH_SERVIDOR");
        return servidor == null || servidor.isBlank() ? "127.0.0.1" : servidor.strip();
    }

    // Comprueba los identificadores UUID antes de utilizar los datos.
    private UUID leerId(JsonNode dato) throws IOException
    {
        if (!dato.isTextual()) throw new IOException("Identificador invalido.");
        try
        {
            UUID id = UUID.fromString(dato.textValue());
            if (id.version() != 4 || !id.toString().equals(dato.textValue()))
                throw new IllegalArgumentException();
            return id;
        }
        catch (IllegalArgumentException e)
        {
            throw new IOException("Identificador invalido.", e);
        }
    }

    // Convierte el JSON de salas en los modelos de la interfaz.
    private List<RoomSummary> convertirSalas(JsonNode datos, GameSummary juego)
        throws IOException
    {
        List<RoomSummary> salas = new ArrayList<>();
        Set<UUID> ids = new HashSet<>();
        for (JsonNode dato : datos)
        {
            if (!dato.isObject()) throw new IOException("Sala invalida.");
            UUID salaId = leerId(dato.path("room_id"));
            UUID juegoId = leerId(dato.path("game_id"));
            JsonNode version = dato.path("game_version");
            JsonNode jugadores = dato.path("players");
            JsonNode maximo = dato.path("max_players");
            JsonNode estado = dato.path("status");
            if (!juegoId.equals(juego.getGameId()) || !ids.add(salaId)
                || !version.isTextual() || version.textValue().isBlank()
                || !jugadores.isIntegralNumber() || !jugadores.canConvertToInt()
                || !maximo.isIntegralNumber() || !maximo.canConvertToInt()
                || maximo.intValue() <= 0 || jugadores.intValue() < 0
                || jugadores.intValue() > maximo.intValue()
                || !estado.isTextual() || !"running".equals(estado.textValue()))
                throw new IOException("Datos de sala invalidos.");
            salas.add(new RoomSummary(salaId, juegoId, version.textValue(),
                jugadores.intValue(), maximo.intValue(), estado.textValue()));
        }
        return salas;
    }

    // Consulta por TCP sin bloquear el hilo grafico de JavaFX.
    private void cargarSalas()
    {
        if (juegoSeleccionado == null || consultaActual != null || operando || SesionCliente.salaActual() != null) return;
        GameSummary juego = juegoSeleccionado;
        String servidor = obtenerServidor();
        tablaSalas.getItems().clear();
        estadoConexion.setText("Consultando salas...");

        Task<List<RoomSummary>> tarea = new Task<>()
        {
            @Override
            protected List<RoomSummary> call() throws IOException
            {
                TcpClient cliente = new TcpClient(servidor);
                return convertirSalas(cliente.listarSalas(juego.getGameId()), juego);
            }
        };
        consultaActual = tarea;
        tarea.setOnSucceeded(evento -> {
            if (consultaActual != tarea) return;
            consultaActual = null;
            List<RoomSummary> salas = tarea.getValue();
            tablaSalas.getItems().setAll(salas);
            estadoConexion.setText(salas.isEmpty()
                ? "Consulta recibida. No hay salas disponibles."
                : "Salas recibidas: " + salas.size() + ".");
        });
        tarea.setOnFailed(evento -> {
            if (consultaActual != tarea) return;
            consultaActual = null;
            tablaSalas.getItems().clear();
            estadoConexion.setText("No se pudieron consultar las salas. Verifica el servidor TCP.");
        });
        tarea.setOnCancelled(evento -> {
            if (consultaActual == tarea) consultaActual = null;
        });
        Thread hilo = new Thread(tarea, "salas-tcp");
        hilo.setDaemon(true);
        hilo.start();
    }

    @FXML
    private void actualizarSalas()
    {
        cargarSalas();
    }

    @FXML
    private void verificarPaquete()
    {
        if (operando || consultaActual != null || juegoSeleccionado == null || SesionCliente.salaActual() != null) return;
        if (SesionCliente.usuario() == null) { estadoConexion.setText("Inicia sesion primero."); return; }
        GameSummary juego = juegoSeleccionado;
        operando = true;
        estadoConexion.setText("Verificando manifest y SHA-256...");
        Task<io.github.judacio500.yahplatform.client.network.PaqueteJuego.Verificado> tarea = new Task<>() {
            @Override protected io.github.judacio500.yahplatform.client.network.PaqueteJuego.Verificado call() throws IOException {
                String base = System.getenv("YAH_PAQUETES");
                if (base == null || base.isBlank()) base = "paquetes";
                JsonNode manifest = SesionCliente.solicitarManifest(juego.getGameId(), juego.getGameVersion());
                return io.github.judacio500.yahplatform.client.network.PaqueteJuego.verificar(
                    java.nio.file.Path.of(base), juego.getGameId(), juego.getGameVersion(), manifest);
            }
        };
        tarea.setOnSucceeded(e -> { operando = false; estadoConexion.setText("Paquete local verificado: manifest, rutas y SHA-256 correctos. No ejecutado."); });
        tarea.setOnFailed(e -> { operando = false; Throwable error = tarea.getException();
            estadoConexion.setText("Paquete no verificado: " + (error instanceof java.nio.file.NoSuchFileException ? "Falta el paquete local o sus recursos." : error instanceof IOException ? error.getMessage() : "Configuracion invalida.")); });
        ejecutar(tarea);
    }

    // Las operaciones de escritura requieren una sesion TLS autenticada.
    @FXML
    private void crearSala()
    {
        ingresar(null);
    }

    @FXML
    private void unirseSala()
    {
        RoomSummary sala = tablaSalas.getSelectionModel().getSelectedItem();
        if (sala == null) { estadoConexion.setText("Primero debes seleccionar una sala."); return; }
        if (sala.getPlayers() >= sala.getMaxPlayers()) { estadoConexion.setText("La sala se encuentra llena."); return; }
        if (!sala.getGameVersion().equals(juegoSeleccionado.getGameVersion())) {
            estadoConexion.setText("La version de la sala no coincide."); return;
        }
        ingresar(sala.getRoomId());
    }

    private void ingresar(UUID sala)
    {
        if (operando || consultaActual != null || juegoSeleccionado == null) return;
        if (SesionCliente.usuario() == null) { estadoConexion.setText("Inicia sesion para ingresar."); return; }
        if (SesionCliente.salaActual() != null) { estadoConexion.setText("Ya estas en una sala. Vuelve al catalogo para salir."); return; }
        GameSummary juego = juegoSeleccionado;
        operando = true;
        estadoConexion.setText(sala == null ? "Creando sala..." : "Uniendose a sala...");
        Task<UUID> tarea = new Task<>() {
            @Override protected UUID call() throws IOException {
                return SesionCliente.ingresar(juego.getGameId(), juego.getGameVersion(), sala);
            }
        };
        tarea.setOnSucceeded(e -> {
            operando = false;
            if (estadoConexion.getScene() == null || SesionCliente.salaActual() == null) return;
            tablaSalas.getItems().clear();
            estadoConexion.setText((sala == null ? "Sala creada: " : "Ingreso correcto: ") + tarea.getValue()
                + ". Estado inicial recibido. Volver al catalogo para salir.");
            iniciarIndicador();
        });
        tarea.setOnFailed(e -> {
            operando = false;
            estadoConexion.setText(tarea.getException() instanceof TlsClient.RechazoServidor
                ? "El servidor rechazo el ingreso. Actualiza las salas."
                : "Ingreso no confirmado. Si se perdio la conexion, vuelve a iniciar sesion.");
        });
        ejecutar(tarea);
    }

    private final Set<javafx.scene.input.KeyCode> teclas = new HashSet<>();
    private boolean eventoPendiente;
    private void actualizarControles() {
        int x = (teclas.contains(javafx.scene.input.KeyCode.RIGHT) ? 1 : 0) - (teclas.contains(javafx.scene.input.KeyCode.LEFT) ? 1 : 0);
        int y = (teclas.contains(javafx.scene.input.KeyCode.UP) ? 1 : 0) - (teclas.contains(javafx.scene.input.KeyCode.DOWN) ? 1 : 0);
        SesionCliente.controles(x, y);
    }
    private void configurarTeclas() {
        tablaSalas.setOnKeyPressed(e -> {
            if (SesionCliente.salaActual() == null || operando) return;
            var k = e.getCode();
            if (k.isArrowKey()) { teclas.add(k); actualizarControles(); e.consume(); }
            if (k == javafx.scene.input.KeyCode.SPACE) {
                if (teclas.add(k) && !eventoPendiente) {
                    eventoPendiente = true;
                    Task<Void> tarea = new Task<>() { protected Void call() throws IOException { SesionCliente.eventoPrueba(); return null; } };
                    tarea.setOnSucceeded(a -> eventoPendiente = false);
                    tarea.setOnFailed(a -> { eventoPendiente = false; estadoConexion.setText("Evento de prueba rechazado."); });
                    ejecutar(tarea);
                }
                e.consume();
            }
        });
        tablaSalas.setOnKeyReleased(e -> { teclas.remove(e.getCode()); actualizarControles(); });
        tablaSalas.focusedProperty().addListener((o, anterior, nuevo) -> { if (!nuevo) { teclas.clear(); actualizarControles(); } });
        tablaSalas.requestFocus();
    }
    private void iniciarIndicador() {
        detenerIndicador();
        configurarTeclas();
        relojUdp = new Timeline(new KeyFrame(Duration.millis(500), e -> {
            if (operando) return;
            SesionCliente.EstadoUdp datos = SesionCliente.estadoUdp();
            if (datos == null) { detenerIndicador(); estadoConexion.setText("Sala cerrada o conexion terminada."); return; }
            estadoConexion.setText((datos.enlazado() ? "UDP conectado" : datos.activo() ? "Esperando UDP" : "UDP no disponible")
                + " | Estado: " + datos.secuencia() + " | Tick: " + datos.tick()
                + " | Recibidos: " + datos.recibidos() + " | Descartados: " + datos.descartados()
                + " | Enviados: " + datos.enviados() + " | TLS: " + datos.tls() + " | Eventos: " + datos.eventos()
                + " | Flechas y espacio en tabla (prueba).");
        }));
        relojUdp.setCycleCount(Timeline.INDEFINITE);
        relojUdp.play();
    }

    private void detenerIndicador() {
        if (relojUdp != null) { relojUdp.stop(); relojUdp = null; }
        teclas.clear(); actualizarControles();
    }

    private void ejecutar(Task<?> tarea)
    {
        Thread hilo = new Thread(tarea, "control-sala-tls");
        hilo.setDaemon(true);
        hilo.start();
    }

    @FXML
    private void volverCatalogo()
    {
        if (operando) return;
        if (SesionCliente.salaActual() != null) {
            operando = true;
            estadoConexion.setText("Abandonando sala...");
            Task<Void> tarea = new Task<>() {
                @Override protected Void call() throws IOException { SesionCliente.abandonar(); return null; }
            };
            tarea.setOnSucceeded(e -> { operando = false; detenerIndicador(); if (estadoConexion.getScene() != null) abrirCatalogo(); });
            tarea.setOnFailed(e -> { operando = false; estadoConexion.setText("Salida no confirmada. Verifica la conexion."); });
            ejecutar(tarea);
            return;
        }
        abrirCatalogo();
    }

    private void abrirCatalogo()
    {
        Stage ventana = (Stage) estadoConexion.getScene().getWindow();
        try
        {
            LauncherApp.mostrarVista(ventana, "/views/catalogo.fxml");
            if (consultaActual != null)
            {
                Task<List<RoomSummary>> anterior = consultaActual;
                consultaActual = null;
                anterior.cancel();
            }
        }
        catch (IOException e)
        {
            estadoConexion.setText("No se pudo cargar el catalogo.");
        }
    }
}
