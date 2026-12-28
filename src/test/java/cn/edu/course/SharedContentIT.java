package cn.edu.course;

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
class SharedContentIT {
    private static final SqlServerTestDatabase fixture = new SqlServerTestDatabase();
    @LocalServerPort int port;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) throws Exception {
        fixture.initialize();
        execute("INSERT dbo.accounts(username,password_hash,role) SELECT N'T003',password_hash,'TEACHER' FROM dbo.accounts WHERE username=N'T001'; INSERT dbo.teachers(teacher_no,display_name) VALUES(N'T003',N'仅负责不授课教师'); INSERT dbo.accounts(username,password_hash,role) SELECT N'EMPTY',password_hash,'STUDENT' FROM dbo.accounts WHERE username=N'S001'; INSERT dbo.students(student_no,display_name) VALUES(N'EMPTY',N'未选课学生')");
        registry.add("spring.datasource.url", fixture::url);
    }
    @AfterAll static void cleanup() throws SQLException { fixture.close(); }

    @Test
    void ownerWhoDoesNotTeachAnyClassCanPublishEditAndDeleteSharedChapters() throws Exception {
        course("CRUD", "T003");
        WebSession owner = login("T003");
        assertThat(owner.get("/teacher/courses").body()).contains("CRUD课程", "课程负责人");
        assertThat(owner.get(base("CRUD") + "/new").statusCode()).isEqualTo(200);
        saved(post(owner, base("CRUD"), form("3", "共享中文章节", "第一行\n第二行", "https://example.com/material?q=1&lang=zh")));
        long id = id("CRUD");
        for (String student : new String[]{"S001", "S002"}) {
            var page = login(student).get(studentPath("CRUD", id));
            assertThat(page.statusCode()).isEqualTo(200);
            assertThat(page.body()).contains("第一行\n第二行", "https://example.com/material?q=1&amp;lang=zh");
            assertThat(page.headers().firstValue("cache-control")).contains("no-store");
        }
        assertThat(owner.get(base("CRUD") + "/" + id + "/edit").body()).contains("第一行\n第二行");
        saved(post(owner, base("CRUD") + "/" + id, form("2", "更新后的章节", "同一份新版正文", "")));
        assertThat(login("S002").get(studentPath("CRUD", id)).body()).contains("同一份新版正文").doesNotContain("example.com/material");
        assertThat(owner.get(base("CRUD") + "/" + id + "/delete").statusCode()).isEqualTo(200);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.chapters WHERE course_code=N'CRUD'")).isEqualTo(1);
        saved(post(owner, base("CRUD") + "/" + id + "/delete", Map.of()));
        assertThat(scalar("SELECT COUNT(*) FROM dbo.chapters WHERE course_code=N'CRUD'")).isZero();
        assertDenied(login("S001").get(studentPath("CRUD", id)));
        assertThat(owner.get("/teacher/courses/CRUD/outline").body()).contains("暂未发布章节");
    }

    @Test
    void instructorsCanReadButCannotForgeAnyContentMaintenanceOperation() throws Exception {
        course("READONLY", "T003"); chapter("READONLY"); long id = id("READONLY");
        WebSession instructor = login("T002"), outsider = login("T003");
        assertThat(instructor.get("/teacher/courses/READONLY/outline").body()).contains("授课教师", "共享章节").doesNotContain("只限选课正文", "发布章节", ">修改<", ">删除<");
        assertThat(instructor.get(base("READONLY") + "/" + id).body()).contains("只限选课正文");
        for (String suffix : new String[]{"/new", "/" + id + "/edit", "/" + id + "/delete"}) assertDenied(instructor.get(base("READONLY") + suffix));
        for (String path : new String[]{base("READONLY"), base("READONLY") + "/" + id, base("READONLY") + "/" + id + "/delete"}) assertDenied(post(instructor, path, form("1", "越权", "不应保存", "")));
        assertDenied(outsider.get("/teacher/courses/DB101/outline"));
        assertDenied(outsider.get(base("DB101") + "/" + id("DB101")));
        assertThat(outsider.get("/teacher/courses").body()).doesNotContain("数据库原理");
    }

    @Test
    void changingOwnerRevokesAllOldSessionWritesAndTransfersExistingContent() throws Exception {
        course("TRANSFER", "T003"); chapter("TRANSFER"); long id = id("TRANSFER");
        WebSession oldOwner = login("T003"), nextOwner = login("T002"), admin = login("admin");
        String staleToken = WebSession.csrf(oldOwner.get(base("TRANSFER") + "/" + id + "/edit"));
        saved(post(admin, "/admin/courses/TRANSFER", Map.of("code", "TRANSFER", "name", "TRANSFER课程", "introduction", "测试简介", "teacherNo", "T002")));
        for (String path : new String[]{base("TRANSFER"), base("TRANSFER") + "/" + id, base("TRANSFER") + "/" + id + "/delete"}) {
            var fields = new HashMap<>(form("2", "越权覆盖", "不应保存", "")); fields.put("_csrf", staleToken);
            assertDenied(oldOwner.post(path, fields));
        }
        assertDenied(oldOwner.get(base("TRANSFER") + "/" + id + "/edit"));
        assertThat(nextOwner.get(base("TRANSFER") + "/" + id + "/edit").body()).contains("只限选课正文");
        saved(post(nextOwner, base("TRANSFER") + "/" + id, form("1", "接管原章节", "接管后的内容", "")));
        assertThat(login("S001").get(studentPath("TRANSFER", id)).body()).contains("接管后的内容");
        assertThat(scalar("SELECT COUNT(*) FROM dbo.teaching_classes WHERE course_code=N'TRANSFER' AND teacher_no=N'T001'")).isEqualTo(1);
    }

    @Test
    void oldOwnerWhoStillTeachesRetainsReadAccessOnly() throws Exception {
        course("STILLTEACH", "T001"); chapter("STILLTEACH"); long id = id("STILLTEACH");
        WebSession oldOwner = login("T001");
        execute("UPDATE dbo.courses SET responsible_teacher_no=N'T003' WHERE course_code=N'STILLTEACH'");
        assertThat(oldOwner.get(base("STILLTEACH") + "/" + id).statusCode()).isEqualTo(200);
        assertDenied(oldOwner.get(base("STILLTEACH") + "/new"));
        assertDenied(post(oldOwner, base("STILLTEACH") + "/" + id, form("1", "越权", "不应保存", "")));
    }

    @Test
    void aQueuedOldOwnerWriteRechecksCommittedOwnershipBeforeChangingContent() throws Exception {
        course("WAITOWNER", "T003"); chapter("WAITOWNER"); long id = id("WAITOWNER");
        WebSession oldOwner = login("T003");
        var fields = new HashMap<>(form("1", "排队旧表单", "不应保存", "")); fields.put("_csrf", token(oldOwner));
        CompletableFuture<HttpResponse<String>> pending;
        try (var connection = fixture.connect(); var statement = connection.createStatement()) {
            connection.setAutoCommit(false);
            statement.executeUpdate("UPDATE dbo.courses SET responsible_teacher_no=N'T002' WHERE course_code=N'WAITOWNER'");
            int blocker; try (var rows = statement.executeQuery("SELECT @@SPID")) { rows.next(); blocker = rows.getInt(1); }
            pending = CompletableFuture.supplyAsync(() -> {
                try { return oldOwner.post(base("WAITOWNER") + "/" + id, fields); }
                catch (Exception failure) { throw new RuntimeException(failure); }
            });
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
            while (scalar("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id=" + blocker + " AND wait_type LIKE 'LCK_M_%'") == 0) {
                if (System.nanoTime() > deadline) throw new AssertionError("Expected the real HTTP content write to wait for the owner change");
                Thread.sleep(25);
            }
            connection.commit();
        }
        assertDenied(pending.get(10, TimeUnit.SECONDS));
        assertThat(login("S001").get(studentPath("WAITOWNER", id)).body()).contains("只限选课正文").doesNotContain("不应保存");
    }

    @Test
    void dropRevokesDirectBodyAndLinkAccessInTheSameLoggedInSession() throws Exception {
        course("REVOKE", "T003"); chapter("REVOKE"); long id = id("REVOKE");
        WebSession student = login("S001");
        assertThat(student.get(studentPath("REVOKE", id)).body()).contains("只限选课正文", "https://example.com/secret");
        saved(post(student, "/student/enrollments/DEMO_OPEN/REVOKE/01/drop", Map.of()));
        assertDenied(student.get(studentPath("REVOKE", id)));
        assertThat(student.get("/student/courses/REVOKE/outline").body()).contains("共享章节", "选课成功后").doesNotContain("只限选课正文", "https://example.com/secret", "/chapters/");
        assertThat(login("S002").get(studentPath("REVOKE", id)).statusCode()).isEqualTo(200);
    }

    @Test
    void anotherTermEnrollmentStillGrantsReadAccessAfterDroppingTheOpenTerm() throws Exception {
        course("MULTITERM", "T003"); chapter("MULTITERM"); long id = id("MULTITERM");
        execute("INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES(N'DEMO_CLOSED',N'MULTITERM',N'01',N'T002',5); INSERT dbo.enrollments(student_no,term_code,course_code,class_no) VALUES(N'S001',N'DEMO_CLOSED',N'MULTITERM',N'01')");
        WebSession student = login("S001");
        saved(post(student, "/student/enrollments/DEMO_OPEN/MULTITERM/01/drop", Map.of()));
        assertThat(student.get(studentPath("MULTITERM", id)).statusCode()).isEqualTo(200);
    }

    @Test
    void unselectedStudentsAndTamperedCourseChapterPairsNeverReceiveBodies() throws Exception {
        course("PAIRONE", "T003"); chapter("PAIRONE");
        course("PAIRTWO", "T003"); chapter("PAIRTWO");
        long one = id("PAIRONE"), two = id("PAIRTWO");
        WebSession empty = login("EMPTY");
        assertThat(empty.get("/student/courses/PAIRONE/outline").body()).contains("共享章节").doesNotContain("只限选课正文", "https://example.com/secret");
        assertDenied(empty.get(studentPath("PAIRONE", one) + "?studentNo=S001"));
        assertDenied(login("S001").get(studentPath("PAIRONE", two)));
        assertDenied(login("T003").get(base("PAIRONE") + "/" + two));
        assertThat(post(login("T003"), base("PAIRONE") + "/" + two + "/delete", Map.of()).statusCode()).isEqualTo(404);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.chapters WHERE course_code=N'PAIRTWO'")).isEqualTo(1);
    }

    @Test
    void plainTextIsEscapedAndLegacyDangerousLinksAreNeverRendered() throws Exception {
        course("ESCAPE", "T003"); WebSession owner = login("T003");
        saved(post(owner, base("ESCAPE"), form("1", "<img src=x onerror=alert(1)>", "<script>alert('x')</script>\n中文 & 引号", "https://example.com/?x=1&y=2")));
        long id = id("ESCAPE");
        var page = login("S001").get(studentPath("ESCAPE", id));
        assertThat(page.body()).contains("&lt;script&gt;", "&lt;img", "中文 &amp; 引号", "rel=\"noopener noreferrer\"").doesNotContain("<script>", "<img");
        execute("UPDATE dbo.chapters SET external_url=N'javascript:alert(1)' WHERE course_code=N'ESCAPE'");
        assertThat(login("S001").get(studentPath("ESCAPE", id)).body()).doesNotContain("javascript:", "外部资料");
    }

    @Test
    void invalidInputAndDuplicatePositionsPreserveExistingContent() throws Exception {
        course("VALIDATE", "T003"); chapter("VALIDATE"); WebSession owner = login("T003"); long id = id("VALIDATE");
        for (String position : new String[]{"0", "-1", "1.5", "1e2", "2147483648", ""}) assertThat(post(owner, base("VALIDATE"), form(position, "标题", "正文", "")).statusCode()).isEqualTo(400);
        for (String title : new String[]{"", "  ", "中".repeat(201)}) assertThat(post(owner, base("VALIDATE"), form("2", title, "正文", "")).statusCode()).isEqualTo(400);
        for (String url : new String[]{"javascript:alert(1)", "data:text/html,x", "file:///C:/test", "//example.com", "https://user:pass@example.com", "https://", "https://example.com/\nfoo", "https://example.com/" + "a".repeat(2000)}) {
            assertThat(post(owner, base("VALIDATE"), form("2", "标题", "正文", url)).statusCode()).isEqualTo(400);
        }
        assertThat(post(owner, base("VALIDATE"), form("1", "重复序号", "不应保存", "")).statusCode()).isEqualTo(409);
        saved(post(owner, base("VALIDATE"), form("2147483647", "中".repeat(200), "", "http://example.com/")));
        long second = scalar("SELECT MAX(chapter_id) FROM dbo.chapters WHERE course_code=N'VALIDATE'");
        assertThat(post(owner, base("VALIDATE") + "/" + second, form("1", "冲突修改", "不应保存", "")).statusCode()).isEqualTo(409);
        assertThat(login("S001").get(studentPath("VALIDATE", id)).body()).contains("只限选课正文").doesNotContain("不应保存");
        assertThat(owner.get(base("VALIDATE") + "/" + second + "/edit").body()).contains("2147483647");
    }

    @Test
    void roleCsrfAndSafeGetRulesApplyToEveryContentWrite() throws Exception {
        course("FILTERS", "T003"); chapter("FILTERS"); long id = id("FILTERS");
        WebSession owner = login("T003");
        assertThat(owner.post(base("FILTERS"), form("2", "没有令牌", "正文", "")).statusCode()).isEqualTo(403);
        for (String user : new String[]{"admin", "S001"}) {
            WebSession session = login(user);
            assertThat(session.get(base("FILTERS") + "/new").statusCode()).isEqualTo(403);
            assertThat(post(session, base("FILTERS"), form("2", "越权", "正文", "")).statusCode()).isEqualTo(403);
        }
        assertThat(browser().get(studentPath("FILTERS", id)).statusCode()).isEqualTo(302);
        assertThat(login("T003").get("/student/courses/FILTERS/outline").statusCode()).isEqualTo(403);
        assertThat(owner.get(base("FILTERS") + "/" + id + "/delete").statusCode()).isEqualTo(200);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.chapters WHERE course_code=N'FILTERS'")).isEqualTo(1);
        assertThat(post(owner, base("FILTERS") + "/99999999", form("2", "不存在", "正文", "")).statusCode()).isEqualTo(404);
        assertThat(login("EMPTY").get("/student/courses/MISSING/outline").statusCode()).isEqualTo(404);
    }

    private WebSession browser() { return new WebSession("http://127.0.0.1:" + port); }
    private WebSession login(String name) throws Exception {
        var session = browser(); String csrf = WebSession.csrf(session.get("/login"));
        saved(session.post("/login", Map.of("username", name, "password", "Demo@2026", "_csrf", csrf))); return session;
    }
    private String token(WebSession session) throws Exception { return WebSession.csrf(session.get("/courses")); }
    private HttpResponse<String> post(WebSession session, String path, Map<String,String> input) throws Exception {
        var values = new HashMap<>(input); values.put("_csrf", token(session)); return session.post(path, values);
    }
    private static Map<String,String> form(String position, String title, String body, String url) { return Map.of("position", position, "title", title, "body", body, "externalUrl", url); }
    private static String base(String code) { return "/teacher/courses/" + code + "/chapters"; }
    private static String studentPath(String code, long id) { return "/student/courses/" + code + "/chapters/" + id; }
    private static void saved(HttpResponse<String> response) { assertThat(response.statusCode()).withFailMessage("Expected redirect: %s %.800s", response.statusCode(), response.body()).isEqualTo(302); }
    private static void assertDenied(HttpResponse<String> response) { assertThat(response.statusCode()).isEqualTo(403); assertThat(response.body()).contains("退出登录").doesNotContain("只限选课正文", "https://example.com/secret", "不应保存"); }
    private static void course(String code, String teacher) throws Exception {
        execute("INSERT dbo.courses(course_code,title,introduction,responsible_teacher_no) VALUES(N'"+code+"',N'"+code+"课程',N'测试简介',N'"+teacher+"'); INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES(N'DEMO_OPEN',N'"+code+"',N'01',N'T001',5),(N'DEMO_OPEN',N'"+code+"',N'02',N'T002',5); INSERT dbo.enrollments(student_no,term_code,course_code,class_no) VALUES(N'S001',N'DEMO_OPEN',N'"+code+"',N'01'),(N'S002',N'DEMO_OPEN',N'"+code+"',N'02')");
    }
    private static void chapter(String code) throws Exception { execute("INSERT dbo.chapters(course_code,position,title,body,external_url) VALUES(N'"+code+"',1,N'共享章节',N'只限选课正文',N'https://example.com/secret')"); }
    private static long id(String code) throws Exception { return scalar("SELECT MIN(chapter_id) FROM dbo.chapters WHERE course_code=N'"+code+"'"); }
    private static int scalar(String sql) throws Exception { try (var c=fixture.connect(); var s=c.createStatement(); var r=s.executeQuery(sql)) { r.next(); return r.getInt(1); } }
    private static void execute(String sql) throws Exception { try (var c=fixture.connect(); var s=c.createStatement()) { s.execute(sql); } }
}
