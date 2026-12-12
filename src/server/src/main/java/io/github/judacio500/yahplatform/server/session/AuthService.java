package io.github.judacio500.yahplatform.server.session;

import io.github.judacio500.yahplatform.server.persistence.UserRepository;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;
import io.github.judacio500.yahplatform.server.network.ConnectionContext;
import io.github.judacio500.yahplatform.server.security.PasswordHasher;
import java.util.UUID;

/* Validate registration and credentials; use PasswordHasher and repository; login delegates to SessionManager. Rate limit failed attempts in network handler. */
public final class AuthService
{
    private final UserRepository users;
    private final SessionManager sessions;

    public AuthService(UserRepository users, SessionManager sessions)
    {
        this.users = users;
        this.sessions = sessions;
    }

    public UUID register(String username, String password)
    {
        validateUsername(username);
        validatePassword(password);

        if(users.findByUsername(username).isPresent())
        {
            throw new ProtocolException(
                "FORBIDDEN", null,
                "Username unavailable", false
            );
        }

        UUID playerId = UUID.randomUUID();

        PasswordHasher.Credential credential = PasswordHasher.hash(password.toCharArray());

        UserRepository.User user =  new UserRepository.User(playerId,username,"player", true, credential);

        users.insert(user);

        return playerId;
    }

    public Session login(ConnectionContext context, String username, String password)
    {
        if(!context.secure || context.closing || context.session != null)
        {
            throw new ProtocolException(
                "FORBIDDEN", null,
                "Invalid connection state", false
            );
        }

        validateUsername(username);
        validatePassword(password);

        UserRepository.User user = users.findByUsername(username).orElseThrow(()->new ProtocolException("UNAUTHORIZED", null,"Invalid credentials", false));
   
        boolean valid = PasswordHasher.verify(password.toCharArray(), user.credential());
    
        if(!valid || !user.active())
        {
            throw new ProtocolException(
                "UNAUTHORIZED", null,
                "Invalid credentials", false
            );
        }

        return sessions.open(context, user.playerId(), user.username(),user.role());
    }

    private void validateUsername(String username)
    {
        if(username == null ||
        !username.matches("[a-z0-9_]{3,32}"))
        {
            throw new ProtocolException(
                "INVALID_PAYLOAD", null,
                "Invalid username format", false
            );
        }
    }

    private void validatePassword(String password)
    {
        if(password == null)
        {
            throw new ProtocolException(
                "INVALID_PAYLOAD", null,
                "Password required", false
            );
        }

        int length = password.codePointCount(
            0, password.length()
        );

        if(length < 12 || length > 128 ||
        password.indexOf('\0') >= 0 ||
        password.codePoints().anyMatch(
            cp -> cp >= 0xD800 && cp <= 0xDFFF))
        {
            throw new ProtocolException(
                "INVALID_PAYLOAD", null,
                "Invalid password format", false
            );
        }
    }
}
