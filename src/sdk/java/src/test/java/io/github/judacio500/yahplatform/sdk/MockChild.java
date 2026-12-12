package io.github.judacio500.yahplatform.sdk;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** Minimal process fixture. Does not depend on Jackson or the C binary. */
public final class MockChild
{
    private static final Pattern ID = Pattern.compile("\"id\":\"([^\"]+)\"");
    private static final Pattern ROOM = Pattern.compile("\"room_id\":\"([^\"]+)\"");

    private static String extract(Pattern pattern, String line)
    {
        var match = pattern.matcher(line);
        if(!match.find()) throw new IllegalArgumentException("Missing fixture field");
        return match.group(1);
    }

    private static void send(String type, String id, String payload)
    {
        System.out.println("{\"version\":1,\"type\":\"" + type + "\"" +
            (id == null ? "" : ",\"id\":\"" + id + "\"") + ",\"payload\":" + payload + "}");
        System.out.flush();
    }

    private static String snapshot(String room, int seq)
    {
        return "{\"room_id\":\"" + room + "\",\"seq\":" + seq + ",\"tick\":" + seq +
            ",\"world\":{\"type\":\"dict\",\"value\":[]}}";
    }

    public static void main(String[] args) throws Exception
    {
        var in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line = in.readLine();
        String room = extract(ROOM, line);
        System.err.println("Mock diagnostic only");
        send("ready", extract(ID, line), "{\"snapshot\":" + snapshot(room, 0) + "}");
        send("snapshot", null, snapshot(room, 5));
        send("snapshot", null, snapshot(room, 2));
        // A reliable marker allows the test to know that both snapshots were read.
        send("game_event", null, "{\"event_id\":\"00000000-0000-4000-8000-000000000099\",\"tick\":5,\"name\":\"marker\",\"public\":false,\"data\":{}}");
        while((line = in.readLine()) != null)
        {
            if(line.contains("\"type\":\"shutdown\""))
            {
                send("bye", extract(ID, line), "{}");
                return;
            }
            if(args.length > 0 && args[0].equals("malformed"))
            {
                System.out.println("not-json");
                System.out.flush();
                Thread.sleep(30_000);
            }
        }
    }
}
