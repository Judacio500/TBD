package io.github.judacio500.yahplatform.client.network;

import java.net.Socket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.core.JsonParser;

public class TcpClient
{
    private static final int PUERTO = 5001;
    private static final int TIEMPO_CONEXION = 5000;
    private static final int TIEMPO_PETICION = 10000;
    private static final int MAX_MENSAJE = 1048576;

    private final String servidor;
    private final int puerto;
    private final ObjectMapper mapper = new ObjectMapper()
        .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
        .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public TcpClient(String servidor)
    {
        this(servidor, PUERTO);
    }

    // Permite elegir un puerto temporal para las pruebas locales.
    TcpClient(String servidor, int puerto)
    {
        if (servidor == null || servidor.isBlank() || puerto < 1 || puerto > 65535)
            throw new IllegalArgumentException("Servidor o puerto invalido.");
        this.servidor = servidor;
        this.puerto = puerto;
    }

    public boolean ping() throws IOException
    {
        solicitar("ping", "pong", mapper.createObjectNode());
        return true;
    }

    public JsonNode listarJuegos() throws IOException
    {
        JsonNode datos = solicitar("catalog_list", "catalog", mapper.createObjectNode());
        if (!datos.path("games").isArray())
            throw new IOException("Catalogo invalido.");
        return datos.get("games");
    }

    public JsonNode listarSalas(UUID gameId) throws IOException
    {
        if (gameId == null || gameId.version() != 4)
            throw new IllegalArgumentException("Identificador de juego invalido.");
        ObjectNode datos = mapper.createObjectNode();
        datos.put("game_id", gameId.toString());
        JsonNode resultado = solicitar("room_list", "rooms", datos);
        if (!resultado.path("rooms").isArray())
            throw new IOException("Lista de salas invalida.");
        return resultado.get("rooms");
    }

    // Una conexion por peticion publica; nunca transmite credenciales.
    private JsonNode solicitar(String tipo, String tipoEsperado, ObjectNode datos)
        throws IOException
    {
        String id = UUID.randomUUID().toString();
        ObjectNode mensaje = mapper.createObjectNode();
        mensaje.put("version", 1);
        mensaje.put("type", tipo);
        mensaje.put("id", id);
        mensaje.set("payload", datos);
        byte[] bytes = mapper.writeValueAsBytes(mensaje);
        if (bytes.length > MAX_MENSAJE)
            throw new IOException("Peticion demasiado grande.");

        try (Socket socket = new Socket())
        {
            socket.connect(new InetSocketAddress(servidor, puerto), TIEMPO_CONEXION);
            long limite = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(TIEMPO_PETICION);
            OutputStream salida = socket.getOutputStream();
            salida.write(bytes);
            salida.write('\n');
            salida.flush();

            JsonNode respuesta = mapper.readTree(leerMensaje(socket, limite));
            if (respuesta == null || !respuesta.isObject()
                || !respuesta.path("version").isIntegralNumber()
                || !respuesta.path("version").canConvertToInt()
                || respuesta.path("version").intValue() != 1
                || !respuesta.path("id").isTextual()
                || !id.equals(respuesta.path("id").textValue())
                || !respuesta.path("type").isTextual()
                || !respuesta.path("payload").isObject())
                throw new IOException("Respuesta TCP invalida.");

            if ("error".equals(respuesta.path("type").textValue()))
                throw new IOException("El servidor rechazo la peticion.");
            if (!tipoEsperado.equals(respuesta.path("type").textValue()))
                throw new IOException("Tipo de respuesta inesperado.");
            return respuesta.get("payload");
        }
    }

    // Lee una linea NDJSON completa, admite LF y CRLF y limita tamano y tiempo.
    private String leerMensaje(Socket socket, long limite) throws IOException
    {
        InputStream entrada = socket.getInputStream();
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        while (true)
        {
            long restante = limite - System.nanoTime();
            if (restante <= 0)
                throw new SocketTimeoutException("Tiempo de peticion agotado.");
            socket.setSoTimeout((int) Math.max(1L,
                TimeUnit.NANOSECONDS.toMillis(restante)));
            int b = entrada.read();
            if (b == -1)
                throw new IOException("Respuesta incompleta: falta el salto de linea.");
            if (b == '\n')
                break;
            if (b == 0)
                throw new IOException("Mensaje con NUL.");
            if (buffer.size() > MAX_MENSAJE)
                throw new IOException("Respuesta demasiado grande.");
            buffer.write(b);
        }
        byte[] bytes = buffer.toByteArray();
        int longitud = bytes.length;
        if (longitud > 0 && bytes[longitud - 1] == '\r')
            longitud--;
        if (longitud == 0 || longitud > MAX_MENSAJE)
            throw new IOException("Longitud de mensaje invalida.");
        String texto = StandardCharsets.UTF_8.newDecoder()
            .decode(ByteBuffer.wrap(bytes, 0, longitud)).toString();
        if (texto.charAt(0) == '\uFEFF' || texto.indexOf('\r') >= 0)
            throw new IOException("Formato NDJSON invalido.");
        return texto;
    }
}
