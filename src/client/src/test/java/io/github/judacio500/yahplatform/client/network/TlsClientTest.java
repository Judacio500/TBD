package io.github.judacio500.yahplatform.client.network;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.UUID;
import java.util.concurrent.*;
import javax.net.ssl.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class TlsClientTest
{
    // Credenciales exclusivamente ficticias de los almacenes temporales.
    private static final String CLAVE = "prueba-local-2026";
    private static final String USUARIO = "jugador_prueba";
    private static final String PASSWORD = "clave-ficticia-2026";
    private static final UUID JUGADOR = UUID.fromString("7947c131-5cdd-4f15-8ed2-90f4d5065eb1");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    @TempDir static Path temporal;
    private static Path confianza, confianzaIncorrecta;
    private static SSLContext contextoServidor;

    @BeforeAll
    static void prepararCertificados() throws Exception
    {
        // Se crean y eliminan con el directorio temporal de JUnit.
        KeyStore servidor = crearAlmacen("servidor");
        KeyStore otro = crearAlmacen("otro");
        confianza = guardarConfianza(servidor, "confianza.jks");
        confianzaIncorrecta = guardarConfianza(otro, "otra-confianza.jks");
        KeyManagerFactory gestores = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        gestores.init(servidor, CLAVE.toCharArray());
        contextoServidor = SSLContext.getInstance("TLSv1.3");
        contextoServidor.init(gestores.getKeyManagers(), null, null);
    }

    private static KeyStore crearAlmacen(String nombre) throws Exception
    {
        Path archivo = temporal.resolve(nombre + ".jks");
        String ejecutable = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("windows")
            ? "keytool.exe" : "keytool";
        Path keytool = Path.of(System.getProperty("java.home"), "bin", ejecutable);
        Process proceso = new ProcessBuilder(keytool.toString(), "-genkeypair", "-alias", "local",
            "-keyalg", "RSA", "-keysize", "2048", "-validity", "7", "-dname", "CN=localhost",
            "-ext", "SAN=dns:localhost", "-storetype", "JKS", "-keystore", archivo.toString(),
            "-storepass", CLAVE, "-keypass", CLAVE, "-noprompt").redirectErrorStream(true).start();
        if (!proceso.waitFor(30, TimeUnit.SECONDS))
        {
            proceso.destroyForcibly();
            throw new IOException("Tiempo agotado al generar el certificado temporal.");
        }
        String salida = new String(proceso.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, proceso.exitValue(), salida);
        KeyStore almacen = KeyStore.getInstance("JKS");
        try (InputStream entrada = Files.newInputStream(archivo))
        { almacen.load(entrada, CLAVE.toCharArray()); }
        return almacen;
    }

    private static Path guardarConfianza(KeyStore origen, String nombre) throws Exception
    {
        KeyStore almacen = KeyStore.getInstance("JKS");
        almacen.load(null, CLAVE.toCharArray());
        almacen.setCertificateEntry("local", origen.getCertificate("local"));
        Path ruta = temporal.resolve(nombre);
        try (OutputStream salida = Files.newOutputStream(ruta))
        { almacen.store(salida, CLAVE.toCharArray()); }
        return ruta;
    }

    private SSLServerSocket abrirServidor() throws IOException
    {
        SSLServerSocket servidor = (SSLServerSocket) contextoServidor.getServerSocketFactory()
            .createServerSocket(0, 1, InetAddress.getByName("localhost"));
        servidor.setEnabledProtocols(new String[]{"TLSv1.3"});
        servidor.setSoTimeout(8000);
        return servidor;
    }

    private ExecutorService trabajador()
    {
        return Executors.newSingleThreadExecutor(t -> {
            Thread hilo = new Thread(t, "servidor-tls-prueba");
            hilo.setDaemon(true);
            return hilo;
        });
    }

    // Responde a una peticion manteniendo el mismo identificador.
    private JsonNode responder(BufferedReader entrada, BufferedWriter salida,
        String tipo, String respuesta, ObjectNode datos) throws IOException
    {
        String linea = entrada.readLine();
        assertNotNull(linea);
        JsonNode solicitud = MAPPER.readTree(linea);
        assertEquals(1, solicitud.path("version").asInt());
        assertEquals(tipo, solicitud.path("type").asText());
        assertTrue(solicitud.path("id").isTextual());
        assertTrue(solicitud.path("payload").isObject());
        ObjectNode mensaje = MAPPER.createObjectNode();
        mensaje.put("version", 1);
        mensaje.put("type", respuesta);
        mensaje.put("id", solicitud.path("id").asText());
        mensaje.set("payload", datos);
        salida.write(MAPPER.writeValueAsString(mensaje));
        salida.write('\n');
        salida.flush();
        return solicitud.get("payload");
    }

    @Test
    void probarSesionTls13() throws Exception
    {
        ExecutorService ejecutor = trabajador();
        try (SSLServerSocket servidor = abrirServidor())
        {
            Future<Void> resultado = ejecutor.submit(() -> {
                try (SSLSocket socket = (SSLSocket) servidor.accept())
                {
                    socket.setSoTimeout(8000);
                    socket.startHandshake();
                    assertEquals("TLSv1.3", socket.getSession().getProtocol());
                    BufferedReader entrada = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
                    BufferedWriter salida = new BufferedWriter(new OutputStreamWriter(socket.getOutputStream(), StandardCharsets.UTF_8));
                    assertEquals(0, responder(entrada, salida, "ping", "pong", MAPPER.createObjectNode()).size());
                    ObjectNode registrado = MAPPER.createObjectNode().put("player_id", JUGADOR.toString());
                    JsonNode registro = responder(entrada, salida, "register", "registered", registrado);
                    assertTrue(USUARIO.equals(registro.path("username").asText()));
                    assertTrue(PASSWORD.equals(registro.path("password").asText()));
                    ObjectNode autenticado = registrado.deepCopy().put("username", USUARIO).put("role", "player");
                    JsonNode login = responder(entrada, salida, "login", "authenticated", autenticado);
                    assertTrue(USUARIO.equals(login.path("username").asText()));
                    assertTrue(PASSWORD.equals(login.path("password").asText()));
                    assertEquals(0, responder(entrada, salida, "logout", "logged_out", MAPPER.createObjectNode()).size());
                    // La misma conexion debe cerrarse despues de logout.
                    assertNull(entrada.readLine());
                }
                return null;
            });
            try (TlsClient cliente = new TlsClient("localhost", servidor.getLocalPort(), confianza, CLAVE.toCharArray()))
            {
                cliente.conectar();
                assertTrue(cliente.ping());
                assertEquals(JUGADOR.toString(), cliente.registrar(USUARIO, PASSWORD).path("player_id").asText());
                JsonNode autenticado = cliente.iniciarSesion(USUARIO, PASSWORD);
                assertEquals(JUGADOR.toString(), autenticado.path("player_id").asText());
                assertEquals("player", autenticado.path("role").asText());
                cliente.cerrarSesion();
                assertThrows(IOException.class, cliente::ping);
            }
            resultado.get(12, TimeUnit.SECONDS);
        }
        finally { ejecutor.shutdownNow(); }
    }

    private void comprobarRechazo(boolean nombreIncorrecto) throws Exception
    {
        ExecutorService ejecutor = trabajador();
        try (SSLServerSocket servidor = abrirServidor())
        {
            Future<Void> resultado = ejecutor.submit(() -> {
                try (SSLSocket socket = (SSLSocket) servidor.accept())
                {
                    socket.setSoTimeout(8000);
                    // No debe completarse un intercambio de aplicacion.
                    try { socket.startHandshake(); assertEquals(-1, socket.getInputStream().read()); }
                    catch (SSLException | SocketException esperado)
                    {
                        // Windows puede cerrar el socket al rechazar el certificado.
                        // El rechazo TLS se verifica tambien en el cliente.
                    }
                }
                return null;
            });
            String host = nombreIncorrecto ? servidor.getInetAddress().getHostAddress() : "localhost";
            Path almacen = nombreIncorrecto ? confianza : confianzaIncorrecta;
            try (TlsClient cliente = new TlsClient(host, servidor.getLocalPort(), almacen, CLAVE.toCharArray()))
            {
                assertThrows(SSLHandshakeException.class, cliente::conectar);
                assertThrows(IOException.class, cliente::ping);
            }
            resultado.get(12, TimeUnit.SECONDS);
        }
        finally { ejecutor.shutdownNow(); }
    }

    @Test
    void rechazarCertificadoNoConfiable() throws Exception
    { comprobarRechazo(false); }

    @Test
    void rechazarNombreIncorrecto() throws Exception
    { comprobarRechazo(true); }
}
