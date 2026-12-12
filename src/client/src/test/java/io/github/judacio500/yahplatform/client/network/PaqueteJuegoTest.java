package io.github.judacio500.yahplatform.client.network;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.io.IOException;
import java.util.UUID;

class PaqueteJuegoTest {
    @TempDir Path base;
    private final UUID juego = UUID.randomUUID();
    private ObjectNode preparar() throws IOException {
        Path cliente = base.resolve(juego.toString()).resolve("1.0.0/client");
        Files.createDirectories(cliente.resolve("assets"));
        Path archivo = Files.writeString(cliente.resolve("prueba.txt"), "archivo ficticio");
        return new ObjectMapper().createObjectNode().put("game_id", juego.toString())
            .put("game_version", "1.0.0").put("protocol_version", 1).put("engine_version", "prueba")
            .put("name", "prueba").put("max_players",1).put("tick_rate",60).put("snapshot_rate",20)
            .put("world_id",UUID.randomUUID().toString()).put("input_schema_version",1)
            .put("client_entry","client/prueba.txt").put("assets_dir","client/assets")
            .put("client_sha256",PaqueteJuego.sha256(archivo));
    }
    @Test void aceptaPaqueteCorrecto() throws IOException {
        var m = preparar(); assertTrue(Files.isRegularFile(PaqueteJuego.verificar(base,juego,"1.0.0",m).ejecutable()));
    }
    @Test void rechazaHashIncorrecto() throws IOException {
        var m = preparar(); m.put("client_sha256", "0".repeat(64));
        assertThrows(IOException.class, () -> PaqueteJuego.verificar(base,juego,"1.0.0",m));
    }
    @Test void rechazaRutaFueraDelPaquete() throws IOException {
        var m = preparar(); m.put("client_entry","../prueba.txt");
        assertThrows(IOException.class, () -> PaqueteJuego.verificar(base,juego,"1.0.0",m));
    }
    @Test void rechazaVersionIncorrecta() throws IOException {
        var m = preparar(); assertThrows(IOException.class, () -> PaqueteJuego.verificar(base,juego,"2.0.0",m));
    }
    @Test void rechazaRecursosAusentes() throws IOException {
        var m = preparar(); Files.delete(base.resolve(juego.toString()).resolve("1.0.0/client/assets"));
        assertThrows(IOException.class, () -> PaqueteJuego.verificar(base,juego,"1.0.0",m));
    }
}
