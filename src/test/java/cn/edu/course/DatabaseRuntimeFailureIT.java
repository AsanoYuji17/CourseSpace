package cn.edu.course;

import java.sql.SQLException;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import static org.assertj.core.api.Assertions.assertThat;

/** Simulates a real failure after successful authentication, affecting only this owned test DB. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DatabaseRuntimeFailureIT {
    private static final SqlServerTestDatabase fixture = new SqlServerTestDatabase();
    @LocalServerPort int port;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) throws Exception {
        fixture.initialize(); registry.add("spring.datasource.url", fixture::url);
        registry.add("spring.datasource.hikari.connection-timeout", () -> "500");
    }
    @AfterAll static void cleanup() throws SQLException { fixture.close(); }
    @Test
    void authenticatedReadAndWriteFailuresStayHelpfulAndRecoveryPreservesData() throws Exception {
        WebSession admin=login("admin"), teacher=login("T001"), student=login("S002");
        String token=WebSession.csrf(teacher.get("/teacher"));
        String target="/teacher/classes/DEMO_CLOSED/DB101/01/students/S001/grade";
        try {
            state("OFFLINE WITH ROLLBACK IMMEDIATE");
            for(var entry:Map.of(admin,"/admin/classes",teacher,"/teacher/classes/DEMO_CLOSED/DB101/01",student,"/student/grades").entrySet()) {
                var page=entry.getKey().get(entry.getValue());
                assertThat(page.statusCode()).isEqualTo(503);
                assertThat(page.body()).contains("数据库连接或查询出现问题").doesNotContain("SQLException","jdbc:sqlserver",fixture.name(),"stacktrace");
                assertThat(page.body()).contains("全部课程与教学班", "退出登录");
                if (entry.getValue().startsWith("/teacher/")) {
                    assertThat(page.body()).contains("教师功能导航", "张老师").doesNotContain("学生功能导航");
                } else if (entry.getValue().startsWith("/student/")) {
                    assertThat(page.body()).contains("学生功能导航", "演示学生乙").doesNotContain("教师功能导航");
                } else assertThat(page.body()).contains("管理员维护");
            }
            assertThat(teacher.post(target,Map.of("grade","90","_csrf",token)).statusCode()).isEqualTo(503);
            assertThat(student.get("/vendor/bootstrap/bootstrap.min.css").statusCode()).isEqualTo(200);
        } finally { state("ONLINE"); }
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
        while(teacher.get("/teacher/classes/DEMO_CLOSED/DB101/01").statusCode()!=200) {
            if(System.nanoTime()>deadline)throw new AssertionError("Expected normal reads after owned database recovery");
            Thread.sleep(100);
        }
        try(var connection=fixture.connect();var statement=connection.createStatement();var rows=statement.executeQuery("SELECT final_grade FROM dbo.enrollments WHERE student_no=N'S001' AND term_code=N'DEMO_CLOSED'")) {
            rows.next();assertThat(rows.getObject(1)).isNull();
        }
        assertThat(student.get("/student/grades").body()).contains("<td>0</td>");
    }
    private WebSession login(String username)throws Exception {
        var session=new WebSession("http://127.0.0.1:"+port);
        assertThat(session.post("/login",Map.of("username",username,"password","Demo@2026","_csrf",WebSession.csrf(session.get("/login")))).statusCode()).isEqualTo(302);
        return session;
    }
    private static void state(String value)throws SQLException {
        if(!fixture.name().matches("course_website_test_[a-f0-9]{32}"))throw new IllegalStateException("Unsafe test database target");
        try(var connection=fixture.connect("master");var statement=connection.createStatement()) {statement.execute("ALTER DATABASE ["+fixture.name()+"] SET "+value);}
    }
}
