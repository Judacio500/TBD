package io.github.judacio500.yahplatform.client.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.concurrent.Task;
import javafx.stage.Stage;
import java.io.IOException;
import javax.net.ssl.SSLException;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.judacio500.yahplatform.client.LauncherApp;
import io.github.judacio500.yahplatform.client.network.TlsClient;
import io.github.judacio500.yahplatform.client.network.SesionCliente;

public class AuthController
{
    @FXML private Label encabezado;
    @FXML private Label mensaje;
    @FXML private TextField usuario;
    @FXML private PasswordField contrasena;
    @FXML private PasswordField confirmacion;
    @FXML private Button accion;
    @FXML private Button cambiar;
    private boolean modoRegistro = false;
    private boolean ocupado = false;

    @FXML
    private void cambiarFormulario()
    {
        if (ocupado) return;
        modoRegistro = !modoRegistro;
        confirmacion.setVisible(modoRegistro);
        confirmacion.setManaged(modoRegistro);
        encabezado.setText(modoRegistro ? "Crear una cuenta" : "Iniciar sesión");
        accion.setText(modoRegistro ? "Registrarse" : "Iniciar sesión");
        cambiar.setText(modoRegistro ? "Volver al inicio de sesión" : "Crear una cuenta");
        usuario.clear();
        contrasena.clear();
        confirmacion.clear();
        mensaje.setText("Ingresa tus datos.");
    }

    private boolean usuarioValido(String nombre)
    {
        return nombre.length() >= 3 && nombre.length() <= 32
            && !nombre.isBlank() && nombre.chars().allMatch(c -> c > 0 && c <= 127);
    }

    private boolean contrasenaValida(String clave)
    {
        int longitud = clave.codePointCount(0, clave.length());
        return longitud >= 12 && longitud <= 128 && clave.indexOf('\0') == -1
            && java.nio.charset.StandardCharsets.UTF_8.newEncoder().canEncode(clave);
    }

    private void bloquear(boolean valor)
    {
        ocupado = valor;
        accion.setDisable(valor);
        cambiar.setDisable(valor);
        usuario.setDisable(valor);
        contrasena.setDisable(valor);
        confirmacion.setDisable(valor);
    }

    // Solo el login exitoso conserva el cliente conectado.
    private record Resultado(TlsClient cliente, String usuario) { }

    @FXML
    private void procesarFormulario()
    {
        if (ocupado) return;
        String nombre = usuario.getText();
        String clave = contrasena.getText();
        boolean registro = modoRegistro;
        if (!usuarioValido(nombre)) {
            mensaje.setText("El usuario debe tener entre 3 y 32 caracteres ASCII.");
            return;
        }
        if (!contrasenaValida(clave)) {
            mensaje.setText("La contraseña debe tener entre 12 y 128 caracteres.");
            return;
        }
        if (registro && !clave.equals(confirmacion.getText())) {
            mensaje.setText("Las contraseñas no coinciden.");
            return;
        }
        Stage ventana = (Stage) accion.getScene().getWindow();
        contrasena.clear();
        confirmacion.clear();
        bloquear(true);
        mensaje.setText("Estableciendo conexión segura...");

        Task<Resultado> tarea = new Task<>() {
            @Override protected Resultado call() throws Exception {
                TlsClient cliente = SesionCliente.conectar();
                boolean conservar = false;
                try {
                    if (registro) {
                        cliente.registrar(nombre, clave);
                        return new Resultado(null, nombre);
                    }
                    JsonNode datos = cliente.iniciarSesion(nombre, clave);
                    Resultado resultado = new Resultado(cliente, datos.path("username").textValue());
                    conservar = true;
                    return resultado;
                } finally {
                    if (!conservar) cliente.close();
                }
            }
        };
        tarea.setOnSucceeded(evento -> {
            bloquear(false);
            Resultado resultado = tarea.getValue();
            if (registro) {
                cambiarFormulario();
                usuario.setText(nombre);
                mensaje.setText("Cuenta registrada. Ahora inicia sesión.");
                return;
            }
            if (!ventana.isShowing()) {
                Thread cierre = new Thread(() -> { try { resultado.cliente().close(); } catch (IOException e) {} });
                cierre.setDaemon(true);
                cierre.start();
                return;
            }
            SesionCliente.iniciar(resultado.cliente(), resultado.usuario(), ventana);
            try { LauncherApp.mostrarVista(ventana, "/views/catalogo.fxml"); }
            catch (IOException e) {
                SesionCliente.cerrar();
                mensaje.setText("No se pudo abrir el catálogo.");
            }
        });
        tarea.setOnFailed(evento -> {
            bloquear(false);
            Throwable error = tarea.getException();
            if (error instanceof TlsClient.RechazoServidor)
                mensaje.setText(registro ? "Registro rechazado. Revisa el usuario." : "Usuario o contraseña incorrectos.");
            else if (error instanceof SSLException)
                mensaje.setText("No se pudo verificar la conexión TLS.");
            else if (error instanceof IllegalStateException)
                mensaje.setText("Configura el almacén de confianza TLS.");
            else mensaje.setText("No se pudo completar la conexión segura.");
        });
        Thread hilo = new Thread(tarea, "autenticacion-tls");
        hilo.setDaemon(true);
        hilo.start();
    }
}
