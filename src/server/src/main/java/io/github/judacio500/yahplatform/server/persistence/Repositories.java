package io.github.judacio500.yahplatform.server.persistence;



/* Dependency bundle. Replace in-memory implementations with JDBC/Mongo adapters, not the service signatures. */
public record Repositories(UserRepository users, CatalogRepository catalog, WorldRepository worlds,
                           LifecycleRepository lifecycle, DocumentRepository documents) {}
