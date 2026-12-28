package cn.edu.course;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthenticationIT {
    private static final SqlServerTestDatabase fixture = new SqlServerTestDatabase();
    private static final String PASSWORD = "Demo@2026";
    @LocalServerPort int port;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        fixture.initialize();
        registry.add("spring.datasource.url", fixture::url);
    }

    @AfterAll
    static void cleanup() throws SQLException { fixture.close(); }

    @Test
    void allSixSeededAccountsUseDatabaseIdentityAndStayWithinTheirRole() throws Exception {
        for (String[] identity : new String[][]{
                {"admin", "/admin", "管理员"}, {"T001", "/teacher", "张老师"}, {"T002", "/teacher", "李老师"},
                {"S001", "/student", "演示学生甲"}, {"S002", "/student", "演示学生乙"}, {"S003", "/student", "演示学生丙"}}) {
            WebSession browser = browser();
            var page = browser.get("/login");
            assertThat(page.statusCode()).isEqualTo(200);
            String anonymousSession = browser.sessionId();
            var login = browser.post("/login", Map.of("username", identity[0], "password", PASSWORD, "_csrf", WebSession.csrf(page)));
            assertRedirect(login, "/home");
            assertThat(browser.sessionId()).isNotEqualTo(anonymousSession);
            assertRedirect(browser.get("/home"), identity[1]);
            var home = browser.get(identity[1]);
            assertThat(home.statusCode()).isEqualTo(200);
            assertThat(home.body()).contains(identity[0], identity[2], "退出登录").doesNotContain(PASSWORD, "$2a$", "password_hash");
            assertThat(home.headers().firstValue("cache-control").orElseThrow()).contains("no-store");
            for (String other : new String[]{"/admin", "/teacher", "/student"}) {
                if (!other.equals(identity[1])) {
                    var denied = browser.get(other);
                    assertThat(denied.statusCode()).isEqualTo(403);
                    assertThat(denied.body()).contains("无法访问此页面").doesNotContain("password_hash", PASSWORD);
                }
            }
        }
    }

    @Test
    void anonymousVisitorsKeepPublicCatalogButMustLogInForEachPrivateHome() throws Exception {
        WebSession browser = browser();
        for (String path : new String[]{"/admin", "/teacher", "/student", "/home", "/admin/users"}) {
            assertRedirect(browser.get(path), "/login");
        }
        assertThat(browser.get("/courses").statusCode()).isEqualTo(200);
        assertThat(browser.get("/vendor/bootstrap/bootstrap.min.css").statusCode()).isEqualTo(200);
        var login = browser.get("/login");
        assertThat(login.body()).contains("autocomplete=\"username\"", "type=\"password\"").doesNotContain(PASSWORD, "name=\"role\"");
        assertThat(login.headers().allValues("set-cookie").toString()).contains("HttpOnly", "SameSite=Lax");
    }

    @Test
    void invalidAndBoundaryCredentialsDoNotAuthenticateOrLeakExistence() throws Exception {
        for (String[] credentials : new String[][]{
                {"S001", "wrong"}, {"UNKNOWN", PASSWORD}, {"", PASSWORD}, {"S001", ""},
                {"x".repeat(41), PASSWORD}, {"admin' OR '1'='1", PASSWORD}, {"S001", "x".repeat(1000)}}) {
            WebSession browser = browser();
            var page = browser.get("/login");
            assertRedirect(browser.post("/login", Map.of("username", credentials[0], "password", credentials[1], "_csrf", WebSession.csrf(page))), "/login?error");
            var error = browser.get("/login?error");
            assertThat(error.body()).contains("账号或密码错误，或账号不可用。").doesNotContain("SQLException", "BadCredentialsException");
            assertRedirect(browser.get("/student"), "/login");
        }
    }

    @Test
    void disabledAccountsAndMissingProfilesCannotLogIn() throws Exception {
        try (var connection = fixture.connect(); var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE dbo.accounts SET is_enabled=0 WHERE username=N'S003'");
            statement.executeUpdate("INSERT dbo.accounts (username,password_hash,role) SELECT N'ORPHAN',password_hash,'TEACHER' FROM dbo.accounts WHERE username=N'T001'");
            try {
                for (String username : new String[]{"S003", "ORPHAN"}) {
                    WebSession browser = browser();
                    var page = browser.get("/login");
                    assertRedirect(browser.post("/login", Map.of("username", username, "password", PASSWORD, "_csrf", WebSession.csrf(page))), "/login?error");
                    assertRedirect(browser.get("/home"), "/login");
                }
            } finally {
                statement.executeUpdate("DELETE dbo.accounts WHERE username=N'ORPHAN'");
                statement.executeUpdate("UPDATE dbo.accounts SET is_enabled=1 WHERE username=N'S003'");
            }
        }
    }

    @Test
    void loginRequiresTheCorrectSessionsCsrfToken() throws Exception {
        WebSession browser = browser();
        browser.get("/login");
        for (String token : new String[]{"", "invalid", WebSession.csrf(browser().get("/login"))}) {
            var fields = token.isEmpty() ? Map.of("username", "admin", "password", PASSWORD)
                    : Map.of("username", "admin", "password", PASSWORD, "_csrf", token);
            assertThat(browser.post("/login", fields).statusCode()).isEqualTo(403);
            assertRedirect(browser.get("/admin"), "/login");
        }
    }

    @Test
    void logoutRequiresPostAndCsrfThenInvalidatesTheOldSession() throws Exception {
        WebSession browser = signedIn("S001");
        String session = browser.sessionId();
        browser.get("/logout");
        assertThat(browser.get("/student").statusCode()).isEqualTo(200);
        assertThat(browser.post("/logout", Map.of()).statusCode()).isEqualTo(403);
        var home = browser.get("/student");
        assertThat(home.statusCode()).isEqualTo(200);
        assertRedirect(browser.post("/logout", Map.of("_csrf", WebSession.csrf(home))), "/login?logout");
        assertThat(browser.get("/login?logout").body()).contains("已退出登录。");
        assertRedirect(browser.get("/student"), "/login");
        var replay = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(base() + "/student"))
                .header("Cookie", "JSESSIONID=" + session).GET().build(), HttpResponse.BodyHandlers.ofString());
        assertRedirect(replay, "/login");
    }

    @Test
    void submittedRoleAndRedirectParametersCannotChangeDatabaseIdentityOrDestination() throws Exception {
        WebSession browser = browser();
        var page = browser.get("/login");
        assertRedirect(browser.post("/login", Map.of("username", "S001", "password", PASSWORD, "_csrf", WebSession.csrf(page),
                "role", "ADMIN", "redirect", "https://example.invalid/")), "/home");
        assertRedirect(browser.get("/home"), "/student");
        assertThat(browser.get("/admin").statusCode()).isEqualTo(403);
        assertRedirect(browser.get("/login"), "/student");
    }

    private WebSession signedIn(String username) throws Exception {
        WebSession browser = browser();
        var page = browser.get("/login");
        assertRedirect(browser.post("/login", Map.of("username", username, "password", PASSWORD, "_csrf", WebSession.csrf(page))), "/home");
        return browser;
    }

    private String base() { return "http://127.0.0.1:" + port; }
    private WebSession browser() { return new WebSession(base()); }
    private static void assertRedirect(HttpResponse<String> response, String destination) {
        assertThat(response.statusCode()).isEqualTo(302);
        URI location = URI.create(response.headers().firstValue("location").orElseThrow());
        assertThat(location.getRawPath() + (location.getRawQuery() == null ? "" : "?" + location.getRawQuery())).isEqualTo(destination);
    }
}
