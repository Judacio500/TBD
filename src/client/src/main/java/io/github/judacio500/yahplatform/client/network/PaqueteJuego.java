package io.github.judacio500.yahplatform.client.network;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

// Valida un paquete local C06; no descarga ni ejecuta archivos.
public final class PaqueteJuego
{
    private PaqueteJuego() { }
    public record Verificado(Path raiz, Path ejecutable, Path recursos) { }

    private static String texto(JsonNode m, String campo) throws IOException {
        JsonNode n = m.path(campo);
        if (!n.isTextual() || n.textValue().isBlank() || n.textValue().indexOf(0) >= 0)
            throw new IOException("Campo invalido: " + campo);
        return n.textValue();
    }
    private static int positivo(JsonNode m, String campo) throws IOException {
        JsonNode n = m.path(campo);
        if (!n.isIntegralNumber() || !n.canConvertToInt() || n.intValue() <= 0)
            throw new IOException("Campo invalido: " + campo);
        return n.intValue();
    }
    private static UUID uuid(JsonNode m, String campo) throws IOException {
        String valor = texto(m, campo);
        try {
            UUID id = UUID.fromString(valor);
            if (id.version() != 4 || !id.toString().equals(valor)) throw new IllegalArgumentException();
            return id;
        } catch (IllegalArgumentException e) { throw new IOException("UUID invalido: " + campo); }
    }
    // Rechaza rutas ambiguas de Windows y segmentos que salgan de la raiz.
    private static String segmento(String s) throws IOException {
        if (s.isEmpty() || s.equals(".") || s.equals("..") || s.endsWith(".") || s.endsWith(" ")
            || !s.matches("[A-Za-z0-9_. -]+") || s.toUpperCase(java.util.Locale.ROOT)
                .matches("(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?"))
            throw new IOException("Ruta local invalida.");
        return s;
    }
    private static Path resolver(Path raiz, String relativa) throws IOException {
        Path ruta = raiz;
        for (String parte : relativa.split("/", -1)) {
            ruta = ruta.resolve(segmento(parte));
            if (Files.isSymbolicLink(ruta)) throw new IOException("No se permiten enlaces simbolicos.");
        }
        Path real = ruta.toRealPath();
        if (!real.startsWith(raiz)) throw new IOException("Ruta fuera del paquete.");
        return real;
    }
    public static String sha256(Path archivo) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream entrada = Files.newInputStream(archivo)) {
                byte[] buffer = new byte[65536]; int n;
                while ((n = entrada.read(buffer)) != -1) digest.update(buffer, 0, n);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) { throw new IOException("SHA-256 no disponible.", e); }
    }
    public static Verificado verificar(Path base, UUID juego, String version, JsonNode m) throws IOException {
        if (m == null || !m.isObject() || juego == null || !juego.equals(uuid(m,"game_id"))
            || !texto(m,"game_version").equals(version)) throw new IOException("Manifest no corresponde al juego o version.");
        segmento(version);
        uuid(m,"world_id"); texto(m,"name"); texto(m,"engine_version");
        if (positivo(m,"protocol_version") != 1) throw new IOException("Protocolo no compatible.");
        positivo(m,"max_players"); positivo(m,"tick_rate"); positivo(m,"snapshot_rate"); positivo(m,"input_schema_version");
        String hash = texto(m,"client_sha256");
        if (!hash.matches("[0-9a-f]{64}")) throw new IOException("SHA-256 invalido.");
        Path baseReal = base.toRealPath();
        Path raiz = resolver(baseReal, juego.toString() + "/" + version);
        if (!Files.isDirectory(raiz)) throw new IOException("Paquete local no encontrado.");
        Path exe = resolver(raiz, texto(m,"client_entry"));
        Path recursos = resolver(raiz, texto(m,"assets_dir"));
        if (!Files.isRegularFile(exe) || !Files.isDirectory(recursos)) throw new IOException("Falta el cliente o sus recursos.");
        if (!hash.equals(sha256(exe))) throw new IOException("SHA-256 no coincide. No utilices este paquete.");
        return new Verificado(raiz, exe, recursos);
    }
}
