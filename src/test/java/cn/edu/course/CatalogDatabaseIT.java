package cn.edu.course;

import cn.edu.course.catalog.CourseCatalogService;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real SQL Server and HTTP; each run owns a separate database, never the demo database. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class CatalogDatabaseIT {
    private static final String DATABASE = "course_website_test_" + UUID.randomUUID().toString().replace("-", "");
    private static final String SERVER = System.getenv().getOrDefault("COURSE_DB_SERVER", "127.0.0.1:1433");
    private static final String OPTIONS = ";integratedSecurity=true;authenticationScheme=NativeAuthentication"
            + ";encrypt=true;trustServerCertificate=true;loginTimeout=5";
    private static boolean databaseCreated;

    @LocalServerPort int port;
    @Autowired CourseCatalogService service;

    private static Connection connect(String catalog) throws SQLException {
        return DriverManager.getConnection("jdbc:sqlserver://" + SERVER + ";databaseName=" + catalog + OPTIONS);
    }

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        try (Connection connection = connect("master")) {
            try (var statement = connection.createStatement()) {
                statement.execute("CREATE DATABASE [" + DATABASE + "]");
                databaseCreated = true;
            }
            connection.setCatalog(DATABASE);
            connection.setAutoCommit(false);
            try {
                for (String file : new String[]{"sql/01-schema.sql", "sql/02-demo-data.sql"}) {
                    try (var statement = connection.createStatement()) {
                        statement.execute(Files.readString(Path.of(file)));
                    }
                }
                connection.commit();
            } catch (Exception failure) {
                connection.rollback();
                cleanup();
                throw failure;
            }
        }
        registry.add("spring.datasource.url", () -> "jdbc:sqlserver://" + SERVER + ";databaseName=" + DATABASE + OPTIONS);
    }

    @AfterAll
    static void cleanup() throws SQLException {
        if (!databaseCreated) return;
        if (!DATABASE.matches("course_website_test_[a-f0-9]{32}")) throw new IllegalStateException("Unsafe cleanup target");
        try (Connection connection = connect("master"); var statement = connection.createStatement()) {
            statement.execute("ALTER DATABASE [" + DATABASE + "] SET SINGLE_USER WITH ROLLBACK IMMEDIATE");
            statement.execute("DROP DATABASE [" + DATABASE + "]");
            databaseCreated = false;
        }
    }

    @Test
    void joinsClassesAndCountsActualEnrollments() {
        var rows = service.listClasses();
        assertThat(rows).hasSize(4);
        var first = rows.stream().filter(r -> r.termCode().equals("DEMO_OPEN") && r.courseCode().equals("DB101")
                && r.classNo().equals("01")).findFirst().orElseThrow();
        assertThat(first.courseTitle()).isEqualTo("数据库原理");
        assertThat(first.teacherName()).isEqualTo("张老师");
        assertThat(first.capacity()).isEqualTo(2);
        assertThat(first.enrolledCount()).isEqualTo(1);
        assertThat(first.remainingSeats()).isEqualTo(1);
        var empty = rows.stream().filter(r -> r.courseCode().equals("JAVA101")).findFirst().orElseThrow();
        assertThat(empty.enrolledCount()).isZero();
        assertThat(empty.remainingSeats()).isEqualTo(30);
        var closed = rows.stream().filter(r -> r.termCode().equals("DEMO_CLOSED")).findFirst().orElseThrow();
        assertThat(closed.enrolledCount()).isEqualTo(3);
        assertThat(closed.remainingSeats()).isEqualTo(37);
    }

    @Test
    void servesChineseCatalogAndLocalStylesWithoutPrivateDetails() throws Exception {
        assertThat(get("/").statusCode()).isEqualTo(302);
        var response = get("/courses");
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("content-type").orElseThrow()).contains("charset=UTF-8");
        assertThat(response.body()).contains("数据库原理", "张老师", "李老师", "共 <span>4</span> 个教学班")
                .doesNotContain("演示学生甲", "S001", "final_grade", "password_hash", "仅选课后可见", "https://learn.microsoft.com/sql/");
        var css = get("/vendor/bootstrap/bootstrap.min.css");
        assertThat(css.statusCode()).isEqualTo(200);
        assertThat(css.body().substring(0, 200)).contains("Bootstrap", "v5.3.8");
        assertThat(get("/css/site.css").statusCode()).isEqualTo(200);
        assertThat(get("/chapters/1").statusCode()).isEqualTo(404);
        assertThat(get("/students").statusCode()).isEqualTo(404);
        var post = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(base() + "/courses"))
                .POST(HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
        assertThat(post.statusCode()).isEqualTo(405);
    }

    @Test
    void rejectsDuplicateAccountAndWrongProfileRole() throws Exception {
        rejected("INSERT dbo.accounts (username, password_hash, role) SELECT username, password_hash, role FROM dbo.accounts WHERE username=N'S001'", 2627);
        rejected("INSERT dbo.teachers (teacher_no, display_name) VALUES (N'S001', N'错误身份')", 547);
        rejected("INSERT dbo.students (student_no, display_name) VALUES (N'UNKNOWN', N'无账号')", 547);
    }

    @Test
    void rejectsInvalidForeignKeyAndDeletionOfReferencedData() throws Exception {
        rejected("UPDATE dbo.teaching_classes SET teacher_no=N'UNKNOWN' WHERE term_code=N'DEMO_OPEN'", 547);
        rejected("INSERT dbo.enrollments (student_no, term_code, course_code, class_no) VALUES (N'S003',N'DEMO_OPEN',N'DB101',N'99')", 547);
        rejected("DELETE FROM dbo.courses WHERE course_code=N'DB101'", 547);
    }

    @Test
    void refusesToRecreateAnExistingSchema() throws Exception {
        rejected(Files.readString(Path.of("sql/01-schema.sql")), 50001);
        assertThat(service.listClasses()).hasSize(4);
    }

    @Test
    void rejectsSameCourseAcrossClassesButAllowsAnotherTerm() throws Exception {
        rejected("INSERT dbo.enrollments (student_no, term_code, course_code, class_no) VALUES (N'S001',N'DEMO_OPEN',N'DB101',N'02')", 2627);
        try (Connection c = connect(DATABASE); var statement = c.createStatement();
             var rows = statement.executeQuery("SELECT COUNT(*) FROM dbo.enrollments WHERE student_no=N'S001' AND course_code=N'DB101'")) {
            rows.next();
            assertThat(rows.getInt(1)).isEqualTo(2);
        }
    }

    @Test
    void rejectsNonPositiveCapacityAndInvalidWindow() throws Exception {
        rejected("UPDATE dbo.teaching_classes SET capacity=0 WHERE term_code=N'DEMO_OPEN'", 547);
        rejected("UPDATE dbo.teaching_classes SET capacity=-1 WHERE term_code=N'DEMO_OPEN'", 547);
        rejected("UPDATE dbo.terms SET enrollment_ends_at=enrollment_starts_at WHERE term_code=N'DEMO_OPEN'", 547);
        rejected("UPDATE dbo.terms SET enrollment_ends_at=DATEADD(second,-1,enrollment_starts_at) WHERE term_code=N'DEMO_OPEN'", 547);
    }

    @Test
    void distinguishesUnrecordedZeroAndFullGradeAndRejectsRangeViolations() throws Exception {
        rejected("UPDATE dbo.enrollments SET final_grade=-1 WHERE student_no=N'S001'", 547);
        rejected("UPDATE dbo.enrollments SET final_grade=101 WHERE student_no=N'S001'", 547);
        try (Connection c = connect(DATABASE); var statement = c.createStatement();
             var rows = statement.executeQuery("SELECT student_no, final_grade FROM dbo.enrollments WHERE term_code=N'DEMO_CLOSED' ORDER BY student_no")) {
            assertThat(rows.next()).isTrue(); assertThat(rows.getObject(2)).isNull();
            assertThat(rows.next()).isTrue(); assertThat(rows.getInt(2)).isZero();
            assertThat(rows.next()).isTrue(); assertThat(rows.getInt(2)).isEqualTo(100);
        }
    }

    @Test
    void reflectsAnEmptyCatalogAndEscapesStoredHtml() throws Exception {
        try (Connection c = connect(DATABASE); var statement = c.createStatement()) {
            statement.executeUpdate("UPDATE dbo.courses SET title=N'<script>alert(1)</script>' WHERE course_code=N'JAVA101'");
            try {
                assertThat(get("/courses").body()).contains("&lt;script&gt;alert(1)&lt;/script&gt;")
                        .doesNotContain("<script>alert(1)</script>");
            } finally {
                statement.executeUpdate("UPDATE dbo.courses SET title=N'Java 程序设计' WHERE course_code=N'JAVA101'");
            }
        }
        // Commit the empty state so the real HTTP request sees it; always restore seed data afterwards.
        try (Connection c = connect(DATABASE); var statement = c.createStatement()) {
            statement.execute("DELETE dbo.enrollments; DELETE dbo.chapters; DELETE dbo.teaching_classes; DELETE dbo.courses; DELETE dbo.terms; DELETE dbo.students; DELETE dbo.teachers; DELETE dbo.accounts;");
            try {
                var response = get("/courses");
                assertThat(response.statusCode()).isEqualTo(200);
                assertThat(response.body()).contains("暂无教学班。").doesNotContain("<table");
            } finally {
                statement.execute(Files.readString(Path.of("sql/02-demo-data.sql")));
            }
        }
    }

    private static void rejected(String sql, int error) throws Exception {
        try (Connection c = connect(DATABASE)) {
            c.setAutoCommit(false);
            try (var statement = c.createStatement()) {
                assertThatThrownBy(() -> statement.executeUpdate(sql)).isInstanceOfSatisfying(SQLException.class,
                        failure -> assertThat(failure.getErrorCode()).isEqualTo(error));
            } finally { c.rollback(); }
        }
    }

    private String base() { return "http://127.0.0.1:" + port; }

    private HttpResponse<String> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(base() + path)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
