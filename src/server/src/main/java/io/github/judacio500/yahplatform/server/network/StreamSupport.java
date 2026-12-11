package io.github.judacio500.yahplatform.server.network;

import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;
import io.github.judacio500.yahplatform.sdk.EngineException;
import java.io.*;
import java.net.*;
import java.util.concurrent.*;

final class StreamSupport
{
    private StreamSupport() {}

    static void close(Socket socket)
    {
        try { socket.close(); }
        catch(IOException ignored) {}
    }

    static boolean error(ConnectionWriter writer, String id, String code, String text, boolean fatal)
    {
        if(!writer.send(ProtocolCodec.error(id, code, text, fatal)))
        {
            writer.close();
            return false;
        }
        if(fatal) writer.finish();
        return !fatal;
    }

    static boolean error(ConnectionWriter writer, ProtocolMessage request, RuntimeException e)
    {
        String id = request == null ? null : request.id();
        if(e instanceof ProtocolException p)
        {
            // Preserve correlation for service exceptions that do not know the request ID.
            return error(writer, p.id == null ? id : p.id, p.code, p.getMessage(), p.fatal);
        }
        if(e instanceof EngineException engine)
        {
            return error(writer, id, "TIMEOUT".equals(engine.code()) ? "TIMEOUT" : "ENGINE_FAILED", "Game engine operation failed", false);
        }
        if(e instanceof IllegalArgumentException)
        {
            return error(writer, id, "WORLD_TOO_LARGE", "Response could not be encoded", false);
        }
        System.err.println("[STREAM] Request failure: " + e.getClass().getSimpleName());
        return error(writer, id, "DB_ERROR", "Server operation failed", false);
    }

    static String readFrame(InputStream in, int timeoutMillis) throws IOException
    {
        long start = System.nanoTime();
        long limit = TimeUnit.MILLISECONDS.toNanos(timeoutMillis);
        return Ndjson.read(new FilterInputStream(in)
        {
            @Override
            public int read() throws IOException
            {
                if(System.nanoTime() - start >= limit)
                {
                    throw new SocketTimeoutException("Frame deadline exceeded");
                }
                int value = super.read();
                if(System.nanoTime() - start >= limit)
                {
                    throw new SocketTimeoutException("Frame deadline exceeded");
                }
                return value;
            }
        });
    }

    static void drain(ConnectionWriter writer, Future<?> task)
    {
        writer.finish();
        if(task == null)
        {
            writer.close();
            return;
        }
        try
        {
            task.get(5000, TimeUnit.MILLISECONDS);
        }
        catch(InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
        catch(ExecutionException | TimeoutException | CancellationException ignored) {}
        finally
        {
            writer.close();
        }
    }
}
