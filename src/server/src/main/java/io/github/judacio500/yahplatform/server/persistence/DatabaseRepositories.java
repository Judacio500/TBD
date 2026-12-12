package io.github.judacio500.yahplatform.server.persistence;


import com.mongodb.ConnectionString;
import com.mongodb.MongoClientSettings;
import com.mongodb.client.*;
import org.bson.Document;
import java.nio.file.Path;
import java.sql.*;
import java.util.concurrent.TimeUnit;

/* Own the Mongo client and a PostgreSQL advisory lock for a single live server per database. */
public final class DatabaseRepositories implements AutoCloseable
{
    private final Connection lease;
    private final MongoClient mongo;
    private final Repositories bundle;

    private DatabaseRepositories(Connection lease, MongoClient mongo, Repositories bundle)
    {
        this.lease = lease;
        this.mongo = mongo;
        this.bundle = bundle;
    }

    public Repositories bundle() { return bundle; }

    public static DatabaseRepositories fromEnvironment()
    {
        JdbcStore sql = new JdbcStore(System.getenv().getOrDefault("YAH_PG_URL","jdbc:postgresql://127.0.0.1:5432/yah_platform"),System.getenv().getOrDefault("YAH_PG_USER","yah_server"),required("YAH_PG_PASSWORD"));
        Connection lease = null;
        MongoClient mongo = null;
        try
        {
            lease = sql.open();
            try(PreparedStatement s = lease.prepareStatement("SELECT pg_try_advisory_lock(1497450576)" ); ResultSet rows = s.executeQuery())
            {
                if(!rows.next() || !rows.getBoolean(1)) throw new IllegalStateException("Database already owned by another server");
            }
            MongoClientSettings settings = MongoClientSettings.builder().applyConnectionString(new ConnectionString(required("YAH_MONGO_URI"))).applyToClusterSettings(b -> b.serverSelectionTimeout(5,TimeUnit.SECONDS)).applyToSocketSettings(b -> b.connectTimeout(5,TimeUnit.SECONDS).readTimeout(5,TimeUnit.SECONDS)).build();
            mongo = MongoClients.create(settings);
            MongoDatabase db = mongo.getDatabase("yah_platform");
            db.runCommand(new Document("ping",1));
            JdbcLifecycleRepository lifecycle = new JdbcLifecycleRepository(sql);
            lifecycle.recoverInterruptedServer();
            Repositories bundle = new Repositories(new JdbcUserRepository(sql),new JdbcCatalogRepository(sql,Path.of(System.getenv().getOrDefault("YAH_PACKAGES_ROOT","packages"))),new MongoWorldRepository(db.getCollection("worlds")),lifecycle,new MongoDocumentRepository(db.getCollection("snapshots"),db.getCollection("game_events")));
            return new DatabaseRepositories(lease,mongo,bundle);
        }
        catch(SQLException | RuntimeException e)
        {
            if(e instanceof SQLException sqlError)
            {
                System.err.println("[SQL] Startup SQLSTATE: " + sqlError.getSQLState());
            }
            if(mongo != null) mongo.close();
            if(lease != null) try { lease.close(); } catch(SQLException ignored) {}
            // Do not print connection URIs or passwords in startup logs.
            throw new IllegalStateException("Database startup failed (check configuration, schemas and exclusive server ownership): " + e.getClass().getSimpleName());
        }
    }

    private static String required(String name)
    {
        String value = System.getenv(name);
        if(value == null || value.isBlank()) throw new IllegalArgumentException("Missing environment variable " + name);
        return value;
    }

    @Override public void close()
    {
        try { mongo.close(); }
        finally { try { lease.close(); } catch(SQLException e) { System.err.println("[SQL] Lease close failed"); } }
    }
}
