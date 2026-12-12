package io.github.judacio500.yahplatform.server.persistence;


import java.sql.*;
import java.util.*;
import io.github.judacio500.yahplatform.server.security.PasswordHasher;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;

public final class JdbcUserRepository implements UserRepository
{
    private final JdbcStore store;
    JdbcUserRepository(JdbcStore store) { this.store = store; }

    @Override public Optional<User> findByUsername(String username)
    {
        return store.transaction(connection ->
        {
            try(PreparedStatement statement = connection.prepareStatement("SELECT user_id,username,role,active,password_hash FROM users WHERE username=?"))
            {
                statement.setString(1, username);
                try(ResultSet rows = statement.executeQuery())
                {
                    if(!rows.next()) return Optional.empty();
                    return Optional.of(new User(rows.getObject("user_id", UUID.class), rows.getString("username"), rows.getString("role"), rows.getBoolean("active"), PasswordHasher.decode(rows.getString("password_hash"))));
                }
            }
        });
    }

    @Override public void insert(User user)
    {
        if(!"player".equals(user.role())) throw new ProtocolException("FORBIDDEN", null, "Only player registration is allowed", false);
        store.transaction(connection ->
        {
            try
            {
                JdbcStore.requireOne(JdbcStore.update(connection, "INSERT INTO users(user_id,username,password_hash,active) VALUES(?,?,?,?)", user.playerId(), user.username(), PasswordHasher.encode(user.credential()), user.active()));
            }
            catch(SQLException e)
            {
                if("23505".equals(e.getSQLState())) throw new ProtocolException("FORBIDDEN", null, "Username unavailable", false);
                throw e;
            }
            return null;
        });
    }
}
