package io.github.judacio500.yahplatform.server.network;

import io.github.judacio500.yahplatform.server.protocol.UdpDispatcher;
import io.github.judacio500.yahplatform.server.protocol.UdpCodec;
import java.net.*;
import java.io.IOException;

public final class UdpServer
{
    private final DatagramSocket socket;
    private final UdpDispatcher dispatcher;
    private volatile boolean running = true;

    public UdpServer(DatagramSocket socket, UdpDispatcher dispatcher)
    {
        this.socket = socket;
        this.dispatcher = dispatcher;
    }

    public void receiveLoop()
    {
        byte[] buffer = new byte[UdpCodec.MAX_DATAGRAM + 1];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        try
        {
            socket.setSoTimeout(1000);
            while(running && !socket.isClosed())
            {
                try
                {
                    packet.setLength(buffer.length);
                    socket.receive(packet);
                    if(packet.getLength() <= UdpCodec.MAX_DATAGRAM)
                    {
                        dispatcher.dispatch(packet.getData(), packet.getOffset(), packet.getLength(), (InetSocketAddress)packet.getSocketAddress());
                    }
                }
                catch(SocketTimeoutException ignored) {}
                catch(IOException e)
                {
                    if(running && !socket.isClosed())
                    {
                        System.err.println("[UDP] I/O failure: " + e.getClass().getSimpleName());
                        // A receive failure must not become a tight retry loop.
                        try { Thread.sleep(50); }
                        catch(InterruptedException interrupted) { Thread.currentThread().interrupt(); break; }
                    }
                }
                catch(RuntimeException e)
                {
                    System.err.println("[UDP] Dispatch failure: " + e.getClass().getSimpleName());
                }
            }
        }
        catch(SocketException e)
        {
            if(running) System.err.println("[UDP] Could not configure socket");
        }
        finally
        {
            close();
        }
    }

    public void close()
    {
        running = false;
        socket.close();
    }
}
