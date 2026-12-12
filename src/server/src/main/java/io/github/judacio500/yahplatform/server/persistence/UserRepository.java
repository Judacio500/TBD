package io.github.judacio500.yahplatform.server.persistence;

import io.github.judacio500.yahplatform.server.security.PasswordHasher.Credential;
import java.util.*;

/* SQL users boundary. Implement unique username and active account checks; never return credentials to clients. */
public interface UserRepository
{
    record User(UUID playerId, String username, String role, boolean active, Credential credential) {}
    Optional<User> findByUsername(String username);
    void insert(User user);
}
