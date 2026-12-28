package cn.edu.course;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.assertj.core.api.Assertions.assertThat;

/** The application really tries an unreachable local database endpoint; no mocked service. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "spring.datasource.url=jdbc:sqlserver://127.0.0.1:1;databaseName=unavailable;integratedSecurity=true;encrypt=true;trustServerCertificate=true;loginTimeout=1",
        "spring.datasource.hikari.connection-timeout=500"
})
class DatabaseUnavailableIT {
    @LocalServerPort int port;

    @Test
    void returnsHelpful503WithoutDatabaseOrExceptionDetails() throws Exception {
        var response = get("/courses");
        assertThat(response.statusCode()).isEqualTo(503);
        assertThat(response.body()).contains("暂时无法读取课程", "重新加载")
                .doesNotContain("SQLException", "jdbc:sqlserver", "127.0.0.1:1", "stacktrace");
    }

    @Test
    void stillServesLocalStylesAndRootRedirectWhenDatabaseIsUnavailable() throws Exception {
        assertThat(get("/").statusCode()).isEqualTo(302);
        assertThat(get("/vendor/bootstrap/bootstrap.min.css").statusCode()).isEqualTo(200);
    }

    @Test
    void rendersLoginAndHandlesActualAuthenticationDatabaseFailure() throws Exception {
        var browser = new WebSession("http://127.0.0.1:" + port);
        var page = browser.get("/login");
        assertThat(page.statusCode()).isEqualTo(200);
        var response = browser.post("/login", java.util.Map.of("username", "admin", "password", "Demo@2026", "_csrf", WebSession.csrf(page)));
        assertThat(response.statusCode()).isEqualTo(302);
        assertThat(response.headers().firstValue("location").orElseThrow()).endsWith("/login?unavailable");
        assertThat(browser.get("/login?unavailable").body()).contains("暂时无法登录，请稍后重试。").doesNotContain("SQLException", "jdbc:sqlserver");
    }

    private HttpResponse<String> get(String path) throws Exception {
        return HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .GET().build(), HttpResponse.BodyHandlers.ofString());
    }
}
