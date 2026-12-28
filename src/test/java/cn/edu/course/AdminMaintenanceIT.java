package cn.edu.course;

import java.net.URI;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AdminMaintenanceIT {
    private static final SqlServerTestDatabase fixture = new SqlServerTestDatabase();
    private static final String PASSWORD = "NewUser@2026";
    @LocalServerPort int port;

    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) throws Exception {
        fixture.initialize(); registry.add("spring.datasource.url", fixture::url);
    }
    @AfterAll static void cleanup() throws SQLException { fixture.close(); }

    @Test
    void createsUpdatesAndDeletesBothPersonKindsWithUsableHashedAccountsAndSessionRevocation() throws Exception {
        for (String[] person : new String[][]{{"teachers", "MT001", "/teacher"}, {"students", "MS001", "/student"}}) {
            WebSession admin = login("admin", "Demo@2026");
            String base = "/admin/" + person[0], code = person[1];
            assertSaved(post(admin, base + "/new", base, Map.of("code", code, "name", "新增师生", "password", PASSWORD)), base);
            try (var c = fixture.connect(); var s = c.prepareStatement("SELECT password_hash,role FROM dbo.accounts WHERE username=?")) {
                s.setString(1, code);
                try (var rows = s.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).startsWith("$2a$").isNotEqualTo(PASSWORD);
                    assertThat(rows.getString(2)).isEqualTo(person[0].equals("teachers") ? "TEACHER" : "STUDENT");
                }
            }
            WebSession personSession = login(code, PASSWORD);
            assertThat(personSession.get(person[2]).body()).contains("新增师生");
            assertSaved(post(admin, base + "/" + code + "/edit", base + "/" + code, Map.of("code", code, "name", "修改姓名", "role", "ADMIN", "password", "ignored")), base);
            assertThat(login(code, PASSWORD).get(person[2]).body()).contains("修改姓名");
            assertThat(admin.get(base).body()).contains(code, "修改姓名").doesNotContain(PASSWORD, "$2a$");
            // GET only confirms deletion; the profile and account still exist.
            assertThat(admin.get(base + "/" + code + "/delete").statusCode()).isEqualTo(200);
            assertThat(scalar("SELECT COUNT(*) FROM dbo.accounts WHERE username=N'" + code + "'")).isEqualTo(1);
            String deletionPath = base + "/" + code.toLowerCase(java.util.Locale.ROOT) + "/delete";
            assertSaved(post(admin, deletionPath, deletionPath, Map.of()), base);
            assertThat(scalar("SELECT COUNT(*) FROM dbo.accounts WHERE username=N'" + code + "'")).isZero();
            var revoked = personSession.get(person[2]);
            assertThat(revoked.statusCode()).isEqualTo(302);
            assertThat(revoked.headers().firstValue("location").orElseThrow()).contains("/login");
            WebSession retry = browser();
            assertThat(post(retry, "/login", "/login", Map.of("username", code, "password", PASSWORD)).headers().firstValue("location").orElseThrow()).contains("?error");
        }
    }

    @Test
    void rejectsDuplicateAndInvalidPersonFormsWithoutLeakingPasswordOrCreatingAccounts() throws Exception {
        WebSession admin = login("admin", "Demo@2026");
        var duplicate = post(admin, "/admin/students/new", "/admin/students", Map.of("code", "T001", "name", "重复", "password", PASSWORD));
        assertThat(duplicate.statusCode()).isEqualTo(409);
        assertThat(duplicate.body()).contains("编号已存在").doesNotContain(PASSWORD);
        for (Map<String,String> invalid : new Map[]{
                Map.of("code", "BAD/ID", "name", "测试", "password", PASSWORD),
                Map.of("code", "x".repeat(41), "name", "测试", "password", PASSWORD),
                Map.of("code", "BAD_NAME", "name", " ", "password", PASSWORD),
                Map.of("code", "BAD_NAME", "name", "名".repeat(51), "password", PASSWORD),
                Map.of("code", "BAD_PASS", "name", "测试", "password", ""),
                Map.of("code", "BAD_PASS", "name", "测试", "password", "密".repeat(25))}) {
            var response = post(admin, "/admin/students/new", "/admin/students", invalid);
            assertThat(response.statusCode()).isEqualTo(400);
            assertThat(response.body()).doesNotContain(PASSWORD);
        }
        assertThat(scalar("SELECT COUNT(*) FROM dbo.accounts WHERE username LIKE N'BAD[_]%' ")).isZero();
        assertThat(post(admin, "/admin/teachers/T001/edit", "/admin/teachers/T001", Map.of("code", "RENAMED", "name", "测试")).statusCode()).isEqualTo(400);
    }

    @Test
    void profileInsertFailureRollsBackTheNewAccount() throws Exception {
        WebSession admin = login("admin", "Demo@2026");
        execute("CREATE TRIGGER dbo.test_reject_teacher ON dbo.teachers AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE teacher_no=N'ROLLBACK_T') INSERT dbo.students(student_no,display_name) VALUES(N'NO_ACCOUNT',N'故障注入'); END");
        try {
            assertThat(post(admin, "/admin/teachers/new", "/admin/teachers", Map.of("code", "ROLLBACK_T", "name", "回滚测试", "password", PASSWORD)).statusCode()).isEqualTo(409);
            assertThat(scalar("SELECT COUNT(*) FROM dbo.accounts WHERE username=N'ROLLBACK_T'")).isZero();
            assertThat(scalar("SELECT COUNT(*) FROM dbo.teachers WHERE teacher_no=N'ROLLBACK_T'")).isZero();
        } finally { execute("DROP TRIGGER dbo.test_reject_teacher"); }
    }

    @Test
    void failedAccountDeleteRollsBackProfileAndKeepsAnExistingSessionValid() throws Exception {
        WebSession admin = login("admin", "Demo@2026");
        assertSaved(post(admin, "/admin/students/new", "/admin/students", Map.of("code", "ROLLBACK_S", "name", "删除回滚", "password", PASSWORD)), "/admin/students");
        WebSession student = login("ROLLBACK_S", PASSWORD);
        execute("CREATE TRIGGER dbo.test_reject_account_delete ON dbo.accounts AFTER DELETE AS BEGIN IF EXISTS(SELECT 1 FROM deleted WHERE username=N'ROLLBACK_S') INSERT dbo.students(student_no,display_name) VALUES(N'NO_ACCOUNT',N'故障注入'); END");
        try {
            assertThat(post(admin, "/admin/students/ROLLBACK_S/delete", "/admin/students/ROLLBACK_S/delete", Map.of()).statusCode()).isEqualTo(409);
            assertThat(scalar("SELECT COUNT(*) FROM dbo.students WHERE student_no=N'ROLLBACK_S'")).isEqualTo(1);
            assertThat(scalar("SELECT COUNT(*) FROM dbo.accounts WHERE username=N'ROLLBACK_S'")).isEqualTo(1);
            assertThat(student.get("/student").statusCode()).isEqualTo(200);
        } finally {
            execute("DROP TRIGGER dbo.test_reject_account_delete");
            post(admin, "/admin/students/ROLLBACK_S/delete", "/admin/students/ROLLBACK_S/delete", Map.of());
        }
    }

    @Test
    void referencedPeopleCoursesTermsAndClassesCannotBeDeleted() throws Exception {
        WebSession admin = login("admin", "Demo@2026");
        for (String path : new String[]{"/admin/teachers/T001", "/admin/students/S001", "/admin/courses/DB101", "/admin/terms/DEMO_OPEN", "/admin/classes/DEMO_OPEN/DB101/01"}) {
            var response = post(admin, path + "/delete", path + "/delete", Map.of());
            assertThat(response.statusCode()).isEqualTo(409);
            assertThat(response.body()).contains("该记录仍被引用，无法删除。").doesNotContain("SQLServerException");
        }
        assertThat(login("T001", "Demo@2026").get("/teacher").statusCode()).isEqualTo(200);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.enrollments")).isEqualTo(5);
    }

    @Test
    void maintainsCourseAndChangesOwnerWithoutChangingExistingChaptersOrClassTeachers() throws Exception {
        WebSession admin = login("admin", "Demo@2026");
        var fields = Map.of("code", "MC01", "name", "测试课程", "introduction", "<script>alert(1)</script>", "teacherNo", "T001");
        assertSaved(post(admin, "/admin/courses/new", "/admin/courses", fields), "/admin/courses");
        assertThat(admin.get("/admin/courses").body()).contains("&lt;script&gt;alert(1)&lt;/script&gt;").doesNotContain("<script>alert(1)</script>");
        assertThat(post(admin, "/admin/courses/new", "/admin/courses", fields).statusCode()).isEqualTo(409);
        assertThat(post(admin, "/admin/courses/new", "/admin/courses", Map.of("code", "INVALID_C", "name", "无效", "teacherNo", "S001")).statusCode()).isEqualTo(409);
        assertThat(post(admin, "/admin/courses/new", "/admin/courses", Map.of("code", "INVALID_C", "name", "无效", "introduction", "x".repeat(2001), "teacherNo", "T001")).statusCode()).isEqualTo(400);
        assertSaved(post(admin, "/admin/courses/MC01/edit", "/admin/courses/MC01", Map.of("code", "MC01", "name", "更新课程", "introduction", "更新简介", "teacherNo", "T002")), "/admin/courses");
        assertSaved(post(admin, "/admin/courses/MC01/delete", "/admin/courses/MC01/delete", Map.of()), "/admin/courses");
        try {
            assertSaved(post(admin, "/admin/courses/DB101/edit", "/admin/courses/DB101", Map.of("code", "DB101", "name", "数据库原理", "introduction", "更新简介", "teacherNo", "T002")), "/admin/courses");
            assertThat(scalar("SELECT COUNT(*) FROM dbo.courses WHERE course_code=N'DB101' AND responsible_teacher_no=N'T002'")).isEqualTo(1);
            assertThat(scalar("SELECT COUNT(*) FROM dbo.chapters WHERE course_code=N'DB101'")).isEqualTo(2);
            assertThat(scalar("SELECT COUNT(*) FROM dbo.teaching_classes WHERE course_code=N'DB101' AND class_no=N'01' AND teacher_no=N'T001'")).isEqualTo(2);
        } finally { execute("UPDATE dbo.courses SET responsible_teacher_no=N'T001' WHERE course_code=N'DB101'"); }
    }

    @Test
    void validatesAndMaintainsTermWindowsWithSecondPrecision() throws Exception {
        WebSession admin = login("admin", "Demo@2026");
        Map<String,String> valid = Map.of("code", "MTERM", "name", "测试学期", "startsAt", "2026-12-28T10:00:01", "endsAt", "2026-12-28T11:00:01");
        assertSaved(post(admin, "/admin/terms/new", "/admin/terms", valid), "/admin/terms");
        for (String badEnd : new String[]{"2026-12-28T10:00:01", "2026-12-28T09:00:01", "not-a-time", "2026-12-28T11:00:01.5"}) {
            var bad = new HashMap<>(valid); bad.put("endsAt", badEnd);
            assertThat(post(admin, "/admin/terms/MTERM/edit", "/admin/terms/MTERM", bad).statusCode()).isEqualTo(400);
        }
        var update = new HashMap<>(valid); update.put("endsAt", "2026-12-29T11:00:02");
        assertSaved(post(admin, "/admin/terms/MTERM/edit", "/admin/terms/MTERM", update), "/admin/terms");
        assertThat(admin.get("/admin/terms").body()).contains("2026-12-29 11:00:02");
        assertSaved(post(admin, "/admin/terms/MTERM/delete", "/admin/terms/MTERM/delete", Map.of()), "/admin/terms");
    }

    @Test
    void validatesClassCapacityKeysAndForeignReferencesAndUpdatesPublicCatalog() throws Exception {
        WebSession admin = login("admin", "Demo@2026");
        Map<String,String> fields = Map.of("termCode", "DEMO_OPEN", "courseCode", "DB101", "classNo", "M01", "teacherNo", "T002", "capacity", "5");
        assertSaved(post(admin, "/admin/classes/new", "/admin/classes", fields), "/admin/classes");
        assertThat(post(admin, "/admin/classes/new", "/admin/classes", fields).statusCode()).isEqualTo(409);
        for (String badCapacity : new String[]{"0", "-1", "1.5", "1e2", "2147483648", ""}) {
            var bad = new HashMap<>(fields); bad.put("capacity", badCapacity);
            assertThat(post(admin, "/admin/classes/new", "/admin/classes", bad).statusCode()).isEqualTo(400);
        }
        for (String foreignKey : new String[]{"termCode", "courseCode", "teacherNo"}) {
            var bad = new HashMap<>(fields); bad.put("classNo", "INVALID"); bad.put(foreignKey, "UNKNOWN");
            assertThat(post(admin, "/admin/classes/new", "/admin/classes", bad).statusCode()).isEqualTo(409);
        }
        var update = new HashMap<>(fields); update.put("teacherNo", "T001"); update.put("capacity", "6");
        assertSaved(post(admin, "/admin/classes/DEMO_OPEN/DB101/M01/edit", "/admin/classes/DEMO_OPEN/DB101/M01", update), "/admin/classes");
        assertThat(browser().get("/courses").body()).contains("M01");
        update.put("classNo", "RENAMED");
        assertThat(post(admin, "/admin/classes/DEMO_OPEN/DB101/M01/edit", "/admin/classes/DEMO_OPEN/DB101/M01", update).statusCode()).isEqualTo(400);
        assertSaved(post(admin, "/admin/classes/DEMO_OPEN/DB101/M01/delete", "/admin/classes/DEMO_OPEN/DB101/M01/delete", Map.of()), "/admin/classes");
        var tooSmall = Map.of("termCode", "DEMO_CLOSED", "courseCode", "DB101", "classNo", "01", "teacherNo", "T001", "capacity", "2");
        assertThat(post(admin, "/admin/classes/DEMO_CLOSED/DB101/01/edit", "/admin/classes/DEMO_CLOSED/DB101/01", tooSmall).statusCode()).isEqualTo(400);
        assertThat(scalar("SELECT capacity FROM dbo.teaching_classes WHERE term_code=N'DEMO_CLOSED' AND course_code=N'DB101' AND class_no=N'01'")).isEqualTo(40);
    }

    @Test
    void capacityUpdateReadsTheCountAfterAnotherWriterCommits() throws Exception {
        WebSession admin = login("admin", "Demo@2026");
        String path = "/admin/classes/DEMO_OPEN/DB101/01";
        String token = WebSession.csrf(admin.get(path + "/edit"));
        try (var c = fixture.connect(); var s = c.createStatement()) {
            c.setAutoCommit(false);
            s.executeQuery("SELECT capacity FROM dbo.teaching_classes WITH(UPDLOCK,HOLDLOCK) WHERE term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND class_no=N'01'").close();
            s.executeUpdate("INSERT dbo.enrollments(student_no,term_code,course_code,class_no) VALUES(N'S003',N'DEMO_OPEN',N'DB101',N'01')");
            var pending = CompletableFuture.supplyAsync(() -> {
                try { return admin.post(path, Map.of("termCode", "DEMO_OPEN", "courseCode", "DB101", "classNo", "01", "teacherNo", "T001", "capacity", "1", "_csrf", token)); }
                catch (Exception failure) { throw new RuntimeException(failure); }
            });
            c.commit();
            assertThat(pending.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(400);
        } finally { execute("DELETE dbo.enrollments WHERE student_no=N'S003' AND term_code=N'DEMO_OPEN' AND course_code=N'DB101'"); }
        assertThat(scalar("SELECT capacity FROM dbo.teaching_classes WHERE term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND class_no=N'01'")).isEqualTo(2);
    }

    @Test
    void rejectsNonAdminsAndMissingCsrfAcrossEveryMaintenanceArea() throws Exception {
        for (String username : new String[]{"T001", "S001"}) {
            WebSession person = login(username, "Demo@2026");
            String csrf = WebSession.csrf(person.get(username.equals("T001") ? "/teacher" : "/student"));
            for (String section : new String[]{"teachers", "students", "courses", "terms", "classes"}) {
                assertThat(person.get("/admin/" + section).statusCode()).isEqualTo(403);
                assertThat(person.get("/admin/" + section + "/new").statusCode()).isEqualTo(403);
                assertThat(person.post("/admin/" + section, Map.of("_csrf", csrf)).statusCode()).isEqualTo(403);
            }
            assertThat(person.get(username.equals("T001") ? "/teacher" : "/student").body()).doesNotContain("教师管理", "学生管理");
        }
        WebSession admin = login("admin", "Demo@2026");
        assertThat(admin.post("/admin/students", Map.of("code", "FORGED", "name", "测试", "password", PASSWORD)).statusCode()).isEqualTo(403);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.accounts WHERE username=N'FORGED'")).isZero();
        assertThat(admin.get("/admin/courses/DOES_NOT_EXIST/edit").statusCode()).isEqualTo(404);
    }

    private WebSession login(String username, String password) throws Exception {
        WebSession browser = browser();
        var response = post(browser, "/login", "/login", Map.of("username", username, "password", password));
        assertSaved(response, "/home"); return browser;
    }
    private HttpResponse<String> post(WebSession browser, String formPath, String target, Map<String,String> fields) throws Exception {
        var form = browser.get(formPath);
        assertThat(form.statusCode()).isEqualTo(200);
        var values = new HashMap<>(fields); values.put("_csrf", WebSession.csrf(form));
        return browser.post(target, values);
    }
    private static void assertSaved(HttpResponse<String> response, String target) {
        assertThat(response.statusCode()).withFailMessage("Expected redirect to %s, got %s: %.1200s", target, response.statusCode(), response.body()).isEqualTo(302);
        assertThat(URI.create(response.headers().firstValue("location").orElseThrow()).getPath()).isEqualTo(target);
    }
    private WebSession browser() { return new WebSession("http://127.0.0.1:" + port); }
    private static int scalar(String sql) throws Exception {
        try (var c = fixture.connect(); var s = c.createStatement(); var rows = s.executeQuery(sql)) { rows.next(); return rows.getInt(1); }
    }
    private static void execute(String sql) throws Exception {
        try (var c = fixture.connect(); var s = c.createStatement()) { s.execute(sql); }
    }
}
