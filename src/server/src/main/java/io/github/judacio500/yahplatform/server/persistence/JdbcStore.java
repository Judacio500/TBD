package io.github.judacio500.yahplatform.server.persistence;


import java.sql.*;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;

/* One JDBC connection per operation; explicit transaction boundaries. */
final class JdbcStore
{
    private final String url, user, password;

    JdbcStore(String url, String user, String password)
    {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    Connection open() throws SQLException
    {
        java.util.Properties props = new java.util.Properties();
        props.setProperty("user", user);
        props.setProperty("password", password);
        props.setProperty("connectTimeout", "5");
        props.setProperty("socketTimeout", "10");
        props.setProperty("options", "-c statement_timeout=5000 -c lock_timeout=3000");
        return DriverManager.getConnection(url, props);
    }

    @FunctionalInterface interface Work<T> { T run(Connection connection) throws SQLException; }

    <T> T transaction(Work<T> work)
    {
        try(Connection connection = open())
        {
            connection.setAutoCommit(false);
            try
            {
                T result = work.run(connection);
                connection.commit();
                return result;
            }
            catch(SQLException | RuntimeException e)
            {
                try { connection.rollback(); }
                catch(SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        }
        catch(SQLException e)
        {
            throw failure(e);
        }
    }

    static int update(Connection connection, String sql, Object... values) throws SQLException
    {
        try(PreparedStatement statement = connection.prepareStatement(sql))
        {
            for(int i = 0; i < values.length; i++) statement.setObject(i + 1, values[i]);
            return statement.executeUpdate();
        }
    }

    static void requireOne(int changed) throws SQLException
    {
        if(changed != 1) throw new SQLException("Unexpected affected row count", "P0001");
    }

    static ProtocolException failure(SQLException e)
    {
        // Driver errors can include field values. Log SQLSTATE only.
        System.err.println("[SQL] Operation failed, state=" + e.getSQLState());
        return new ProtocolException("DB_ERROR", null, "Database operation failed", false);
    }
}
