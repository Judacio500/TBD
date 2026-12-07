import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

public class Main {
    /** TODO: construir el mensaje de tu protocolo a partir de la entrada.
     * Por ahora se transmite el texto sin cambios. */
    private static String encodeMessage(String userInput) {
        return userInput;
    }

    /** TODO: interpretar los mensajes de C. Se ejecuta en el hilo receptor.
     * No presupongas que cada mensaje es respuesta a una solicitud. */
    private static void handleMessage(String message) {
        System.out.println("[C -> Java] " + message);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("Uso: java -cp build Main ruta_al_ejecutable_C");
            return;
        }

        try (Ipc ipc = new Ipc(Path.of(args[0]))) {
            // Leer stdout de C independientemente de la entrada de consola.
            // No suponemos que cada envío tenga exactamente una respuesta.
            Thread receiver = new Thread(() -> {
                try {
                    String message;
                    while ((message = ipc.receive()) != null) {
                        handleMessage(message);
                    }
                } catch (IOException e) {
                    System.err.println("[Java] Error leyendo C: " + e.getMessage());
                }
            }, "c-stdout");
            receiver.setDaemon(true);
            receiver.start();

            System.err.println("[Java] Escribe mensajes. EOF para terminar (Ctrl+D / Ctrl+Z y Enter).");
            BufferedReader console = new BufferedReader(new InputStreamReader(
                    System.in, StandardCharsets.UTF_8));
            String message;
            while ((message = console.readLine()) != null) {
                try {
                    ipc.send(encodeMessage(message));
                } catch (IllegalArgumentException e) {
                    System.err.println("[Java] " + e.getMessage());
                }
            }

            ipc.closeInput();
            if (!ipc.awaitExit(5)) {
                System.err.println("[Java] El hijo no termino; se forzara el cierre.");
            } else {
                receiver.join(2000);
                System.err.println("[Java] Exit code: " + ipc.exitCode());
            }
        }
    }
}
