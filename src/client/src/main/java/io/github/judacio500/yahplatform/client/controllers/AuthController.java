package io.github.judacio500.yahplatform.client.controllers;

import javafx.fxml.FXML;
import javafx.scene.control.*;

public class AuthController
{
    // componentes definidos en el archivo FXML
    @FXML private Label encabezado;
    @FXML private Label mensaje;

    @FXML private TextField usuario;

    @FXML private PasswordField contrasena;
    @FXML private PasswordField confirmacion;

    @FXML private Button accion;
    @FXML private Button cambiar;

    // indica si estamos en el formulario de registro
    private boolean modoRegistro = false;

    // cambia entre inicio de sesion y registro
    @FXML
    private void cambiarFormulario()
    {
        modoRegistro = !modoRegistro;

        confirmacion.setVisible(modoRegistro);
        confirmacion.setManaged(modoRegistro);

        if(modoRegistro)
        {
            encabezado.setText("Crear una cuenta");
            accion.setText("Registrarse");
            cambiar.setText("Volver al inicio de sesión");
        }
        else
        {
            encabezado.setText("Iniciar sesión");
            accion.setText("Iniciar sesión");
            cambiar.setText("Crear una cuenta");
        }

        usuario.clear();
        contrasena.clear();
        confirmacion.clear();

        mensaje.setText("Servidor no conectado");
    }

    // valida la longitud y los caracteres del usuario
    private boolean usuarioValido(String nombre)
    {
        return nombre.length() >= 3
            && nombre.length() <= 32
            && !nombre.isBlank()
            && nombre.chars().allMatch(c -> c > 0 && c <= 127);
    }

    // valida la longitud de la contrasena
    private boolean contrasenaValida(String clave)
    {
        int longitud = clave.codePointCount(0, clave.length());

        return longitud >= 12
            && longitud <= 128
            && clave.indexOf('\0') == -1;
    }

    // procesa y valida los datos del formulario
    @FXML
    private void procesarFormulario()
    {
        String nombre = usuario.getText();
        String clave = contrasena.getText();

        if(!usuarioValido(nombre))
        {
            mensaje.setText(
                "El usuario debe tener entre 3 y 32 caracteres ASCII."
            );
            return;
        }

        if(!contrasenaValida(clave))
        {
            mensaje.setText(
                "La contraseña debe tener entre 12 y 128 caracteres."
            );
            return;
        }

        if(modoRegistro)
        {
            if(!clave.equals(confirmacion.getText()))
            {
                mensaje.setText("Las contraseñas no coinciden.");
                return;
            }

            mensaje.setText(
                "Registro pendiente de conexión TLS."
            );
        }
        else
        {
            mensaje.setText(
                "Autenticación pendiente de conexión TLS."
            );
        }

        contrasena.clear();
        confirmacion.clear();
    }
}
