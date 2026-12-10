package io.github.judacio500.yahplatform.server.network;

import io.github.judacio500.yahplatform.server.protocol.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.function.Consumer;

/* One writer per connection. Reliable frames FIFO and one latest pending snapshot. False offer means caller must handle overload. Close socket to unblock a stalled writer. */
public final class ConnectionWriter implements Runnable, AutoCloseable
{
    private final Socket socket;
    private final Consumer<IOException> onFailure;
    private final ArrayDeque<byte[]> reliable = new ArrayDeque<>();
    private byte[] latest;
    private int queuedBytes;
    private boolean closed;
    private boolean drain;

    public ConnectionWriter(Socket socket, Consumer<IOException> onFailure)
    {
        this.socket = socket;
        this.onFailure = onFailure;
    }

    public boolean send(ObjectNode message)
    {
        byte[] frame = JsonUtils.encode(message);
        synchronized(this)
        {
            if(closed || drain || reliable.size() >= 128 || queuedBytes + frame.length > 8 * Ndjson.MAX_BYTES)
            {
                return false;
            }
            reliable.addLast(frame);
            queuedBytes += frame.length;
            notifyAll();
            return true;
        }
    }

    public boolean sendLatest(ObjectNode message)
    {
        byte[] frame = JsonUtils.encode(message);
        synchronized(this)
        {
            if(closed || drain)
            {
                return false;
            }
            latest = frame;
            notifyAll();
            return true;
        }
    }

    public synchronized void discardLatest()
    {
        latest = null;
    }

    public synchronized void finish()
    {
        drain = true;
        latest = null;
        notifyAll();
    }

    private synchronized byte[] take() throws InterruptedException
    {
        while(!closed && !drain && reliable.isEmpty() && latest == null)
        {
            wait();
        }
        if(closed)
        {
            return null;
        }
        if(!reliable.isEmpty())
        {
            byte[] frame = reliable.removeFirst();
            queuedBytes -= frame.length;
            return frame;
        }
        byte[] frame = latest;
        latest = null;
        return frame;
    }

    @Override
    public void run()
    {
        try
        {
            OutputStream out = new BufferedOutputStream(socket.getOutputStream());
            byte[] frame;
            while((frame = take()) != null)
            {
                Ndjson.write(out, frame);
            }
        }
        catch(IOException e)
        {
            onFailure.accept(e);
        }
        catch(InterruptedException e)
        {
            Thread.currentThread().interrupt();
        }
        finally
        {
            close();
        }
    }

    @Override
    public void close()
    {
        synchronized(this)
        {
            closed = true;
            reliable.clear();
            queuedBytes = 0;
            latest = null;
            notifyAll();
        }
        try { socket.close(); }
        catch(IOException ignored) {}
    }
}
