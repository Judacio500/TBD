import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/** Transporte local; no interpreta operaciones ni conoce YAHAIRA. */
public final class Ipc implements AutoCloseable {
    public static final int MAX_LINE = 4096;
    private final Process child;
    private final BufferedWriter toC;
    private final BufferedReader fromC;

    public Ipc(Path executable) throws IOException {
        // PIPE es el valor por defecto para stdin y stdout.
        // stderr queda aparte: los logs de C no contaminan los mensajes.
        child = new ProcessBuilder(executable.toAbsolutePath().toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
        // Los nombres de los streams se leen desde la perspectiva de Java.
        toC = new BufferedWriter(new OutputStreamWriter(
                child.getOutputStream(), StandardCharsets.UTF_8));
        fromC = new BufferedReader(new InputStreamReader(
                child.getInputStream(), StandardCharsets.UTF_8));
    }

    /** Endpoint de salida Java -> C. Solo añade el delimitador y hace flush. */
    public synchronized void send(String message) throws IOException {
        if (message.indexOf('\n') >= 0 || message.indexOf('\r') >= 0 ||
                message.indexOf('\0') >= 0 ||
                message.getBytes(StandardCharsets.UTF_8).length > MAX_LINE) {
            throw new IllegalArgumentException("Frame invalido (max 4096 bytes, sin CR/LF/NUL)");
        }
        toC.write(message);
        toC.write('\n');
        toC.flush();
    }

    /** Endpoint de entrada C -> Java. Bloquea hasta una línea o EOF (null).
     * Solo debe llamarlo un hilo lector. El hijo de este laboratorio es confiable. */
    public String receive() throws IOException {
        String message = fromC.readLine();
        if (message != null && message.getBytes(StandardCharsets.UTF_8).length > MAX_LINE) {
            throw new IOException("Frame de C demasiado largo");
        }
        return message;
    }

    /** C recibe EOF cuando termine de leer los datos pendientes. */
    public synchronized void closeInput() throws IOException {
        toC.close();
    }

    public boolean awaitExit(long seconds) throws InterruptedException {
        return child.waitFor(seconds, TimeUnit.SECONDS);
    }

    public int exitCode() { return child.exitValue(); }

    @Override public void close() throws IOException {
        try {
            closeInput();
        } finally {
            if (child.isAlive()) child.destroyForcibly();
            fromC.close();
        }
    }
}
