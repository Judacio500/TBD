package io.github.judacio500.yahplatform.client.network;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TcpClientTest
{
    private final ObjectMapper mapper = new ObjectMapper();

    @FunctionalInterface
    interface Accion
    {
        void ejecutar(TcpClient cliente) throws Exception;
    }

    // Servidor temporal: recibe una solicitud NDJSON y devuelve una respuesta.
    // No necesita el servidor real ni modifica sus archivos.
    private void intercambiar(String solicitud, String respuesta,
                              ObjectNode datos, boolean idIncorrecto,
                              Consumer<JsonNode> comprobar, Accion accion)
            throws Exception
    {
        try (ServerSocket servidor = new ServerSocket(
                0, 1, InetAddress.getByName("127.0.0.1")))
        {
            servidor.setSoTimeout(5000);
            ExecutorService executor = Executors.newSingleThreadExecutor();
            try
            {
                Future<Void> tarea = executor.submit(() -> {
                    try (Socket socket = servidor.accept())
                    {
                        socket.setSoTimeout(5000);
                        BufferedReader entrada = new BufferedReader(
                            new InputStreamReader(socket.getInputStream(),
                                                  StandardCharsets.UTF_8));
                        BufferedWriter salida = new BufferedWriter(
                            new OutputStreamWriter(socket.getOutputStream(),
                                                   StandardCharsets.UTF_8));

                        String linea = entrada.readLine();
                        assertNotNull(linea);
                        JsonNode mensaje = mapper.readTree(linea);
                        assertEquals(1, mensaje.path("version").asInt());
                        assertEquals(solicitud, mensaje.path("type").asText());
                        assertTrue(mensaje.path("id").isTextual());
                        assertFalse(mensaje.path("id").asText().isBlank());
                        assertTrue(mensaje.path("payload").isObject());
                        comprobar.accept(mensaje.path("payload"));

                        ObjectNode resultado = mapper.createObjectNode();
                        resultado.put("version", 1);
                        resultado.put("type", respuesta);
                        resultado.put("id", idIncorrecto
                            ? "id-incorrecto" : mensaje.path("id").asText());
                        resultado.set("payload", datos);
                        salida.write(mapper.writeValueAsString(resultado));
                        salida.write('\n');
                        salida.flush();
                    }
                    return null;
                });

                TcpClient cliente = new TcpClient("127.0.0.1", servidor.getLocalPort());
                accion.ejecutar(cliente);
                tarea.get(6, TimeUnit.SECONDS);
            }
            finally
            {
                executor.shutdownNow();
            }
        }
    }

    @Test
    void probarPing() throws Exception
    {
        intercambiar("ping", "pong", mapper.createObjectNode(), false,
            datos -> assertEquals(0, datos.size()),
            cliente -> assertTrue(cliente.ping()));
    }

    @Test
    void probarCatalogo() throws Exception
    {
        String gameId = UUID.randomUUID().toString();
        ObjectNode datos = mapper.createObjectNode();
        ObjectNode juego = datos.putArray("games").addObject();
        juego.put("game_id", gameId);
        juego.put("name", "Escape the Maw");
        juego.put("game_version", "1.0.0");
        juego.put("description", "Juego de prueba");
        juego.put("max_players", 4);

        intercambiar("catalog_list", "catalog", datos, false,
            peticion -> assertEquals(0, peticion.size()), cliente -> {
                JsonNode resultado = cliente.listarJuegos();
                assertNotNull(resultado);
                JsonNode juegos = resultado.isArray() ? resultado : resultado.path("games");
                assertTrue(juegos.isArray());
                assertEquals(1, juegos.size());
                assertEquals(gameId, juegos.get(0).path("game_id").asText());
                assertEquals("Escape the Maw", juegos.get(0).path("name").asText());
            });
    }

    @Test
    void probarSalas() throws Exception
    {
        UUID gameId = UUID.randomUUID();
        String roomId = UUID.randomUUID().toString();
        ObjectNode datos = mapper.createObjectNode();
        ObjectNode sala = datos.putArray("rooms").addObject();
        sala.put("room_id", roomId);
        sala.put("game_id", gameId.toString());
        sala.put("game_version", "1.0.0");
        sala.put("players", 1);
        sala.put("max_players", 4);
        sala.put("status", "running");

        intercambiar("room_list", "rooms", datos, false,
            peticion -> assertEquals(gameId.toString(), peticion.path("game_id").asText()),
            cliente -> {
                JsonNode resultado = cliente.listarSalas(gameId);
                assertNotNull(resultado);
                JsonNode salas = resultado.isArray() ? resultado : resultado.path("rooms");
                assertTrue(salas.isArray());
                assertEquals(1, salas.size());
                assertEquals(roomId, salas.get(0).path("room_id").asText());
            });
    }

    @Test
    void rechazarIdentificadorIncorrecto() throws Exception
    {
        ObjectNode datos = mapper.createObjectNode();
        datos.putArray("games");
        intercambiar("catalog_list", "catalog", datos, true,
            peticion -> assertEquals(0, peticion.size()),
            cliente -> assertThrows(IOException.class, cliente::listarJuegos));
    }
}
