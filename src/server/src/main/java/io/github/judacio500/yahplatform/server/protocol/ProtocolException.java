package io.github.judacio500.yahplatform.server.protocol;



/* Protocol failures carry a safe error code, optional correlation ID and fatal flag. Never log credentials. */
public final class ProtocolException extends RuntimeException
{
    public final String code;
    public final String id;
    public final boolean fatal;

    public ProtocolException(String code, String id, String message, boolean fatal)
    {
        super(message);
        this.code = code;
        this.id = id;
        this.fatal = fatal;
    }
}
