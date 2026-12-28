import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;

/** Source-file Java entry point; no Maven build or application schema is needed for probe. */
class DatabaseTool {
    private static final String DATABASE = "course_website_demo";

    public static void main(String[] args) throws Exception {
        String server = System.getenv().getOrDefault("COURSE_DB_SERVER", "127.0.0.1:1433");
        String url = "jdbc:sqlserver://" + server
                + ";databaseName=master;integratedSecurity=true;authenticationScheme=NativeAuthentication"
                + ";encrypt=true;trustServerCertificate=true;loginTimeout=5";
        Class.forName("com.microsoft.sqlserver.jdbc.SQLServerDriver");
        try (Connection connection = DriverManager.getConnection(url)) {
            try (var statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery("SELECT CAST(SERVERPROPERTY('ProductVersion') AS varchar(50)), "
                         + "encrypt_option FROM sys.dm_exec_connections WHERE session_id = @@SPID")) {
                if (!rows.next()) throw new IllegalStateException("Connection metadata unavailable");
                System.out.println("JDBC read-only probe: SQL Server " + rows.getString(1)
                        + ", encrypted=" + rows.getString(2));
            }
            String action = args.length == 0 ? "probe" : args[0];
            if (action.equals("probe")) return;
            if (!action.equals("init")) throw new IllegalArgumentException("Expected probe or init");
            try (var statement = connection.createStatement();
                 ResultSet rows = statement.executeQuery("SELECT DB_ID(N'" + DATABASE + "')")) {
                rows.next();
                if (rows.getObject(1) != null) {
                    throw new IllegalStateException(DATABASE + " already exists; initialization refused. No data changed.");
                }
            }
            // No DROP or reset path: initialization is intentionally restricted to a fresh demo database.
            try (var statement = connection.createStatement()) {
                statement.executeUpdate("CREATE DATABASE [" + DATABASE + "]");
            }
            connection.setCatalog(DATABASE);
            connection.setAutoCommit(false);
            try {
                for (String file : new String[]{"sql/01-schema.sql", "sql/02-demo-data.sql"}) {
                    try (var statement = connection.createStatement()) {
                        statement.execute(Files.readString(Path.of(file), StandardCharsets.UTF_8));
                    }
                }
                connection.commit();
                System.out.println("Initialized " + DATABASE + " with fictional sample data.");
            } catch (Exception failure) {
                connection.rollback();
                throw new IllegalStateException("Initialization rolled back; the new empty database remains for inspection.", failure);
            }
        }
    }
}
