package io.github.judacio500.yahplatform.sdk;

/** An IPC or room failure. Not a game-specific authorization decision. */
public final class EngineException extends RuntimeException
{
    private final String code;
    private final boolean fatal;

    public EngineException(String code, String message, boolean fatal)
    {
        super(message);
        this.code = code;
        this.fatal = fatal;
    }

    public EngineException(String code, String message, Throwable cause)
    {
        super(message, cause);
        this.code = code;
        this.fatal = true;
    }

    public String code()
    {
        return code;
    }

    public boolean fatal()
    {
        return fatal;
    }
}
