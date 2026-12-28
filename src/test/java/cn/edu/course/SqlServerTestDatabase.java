package cn.edu.course;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;

/** One disposable database per test class; cleanup never targets a configured application database. */
final class SqlServerTestDatabase implements AutoCloseable {
    private final String name = "course_website_test_" + UUID.randomUUID().toString().replace("-", "");
    private final String server = System.getenv().getOrDefault("COURSE_DB_SERVER", "127.0.0.1:1433");
    private static final String OPTIONS = ";integratedSecurity=true;authenticationScheme=NativeAuthentication"
            + ";encrypt=true;trustServerCertificate=true;loginTimeout=5";
    private boolean created;

    String name() { return name; }
    String url() { return "jdbc:sqlserver://" + server + ";databaseName=" + name + OPTIONS; }
    Connection connect() throws SQLException { return connect(name); }
    Connection connect(String catalog) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlserver://" + server + ";databaseName=" + catalog + OPTIONS);
    }

    void initialize() throws Exception {
        try (Connection connection = connect("master")) {
            try (var statement = connection.createStatement()) {
                statement.execute("CREATE DATABASE [" + name + "]");
                created = true;
            }
            connection.setCatalog(name);
            connection.setAutoCommit(false);
            try {
                for (String file : new String[]{"sql/01-schema.sql", "sql/02-demo-data.sql"}) {
                    try (var statement = connection.createStatement()) { statement.execute(Files.readString(Path.of(file))); }
                }
                connection.commit();
            } catch (Exception failure) {
                connection.rollback();
                throw failure;
            }
        } catch (Exception failure) {
            try { close(); } catch (SQLException cleanupFailure) { failure.addSuppressed(cleanupFailure); }
            throw failure;
        }
    }

    @Override
    public void close() throws SQLException {
        if (!created) return;
        if (!name.matches("course_website_test_[a-f0-9]{32}")) throw new IllegalStateException("Unsafe cleanup target");
        try (Connection connection = connect("master"); var statement = connection.createStatement()) {
            statement.execute("ALTER DATABASE [" + name + "] SET SINGLE_USER WITH ROLLBACK IMMEDIATE");
            statement.execute("DROP DATABASE [" + name + "]");
            created = false;
        }
    }
}
