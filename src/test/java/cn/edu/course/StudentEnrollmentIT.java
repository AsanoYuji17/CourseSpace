package cn.edu.course;

import cn.edu.course.enrollment.StudentEnrollmentMapper;
import java.net.URI;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class StudentEnrollmentIT {
    private static final SqlServerTestDatabase fixture = new SqlServerTestDatabase();
    @LocalServerPort int port;

    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) throws Exception {
        fixture.initialize();
        execute("INSERT dbo.accounts(username,password_hash,role) SELECT added.code,a.password_hash,'STUDENT' FROM dbo.accounts a CROSS JOIN (VALUES(N'S004'),(N'S005'),(N'S006'),(N'EMPTY')) added(code) WHERE a.username=N'S003'; INSERT dbo.students(student_no,display_name) VALUES(N'S004',N'测试学生四'),(N'S005',N'测试学生五'),(N'S006',N'测试学生六'),(N'EMPTY',N'空课表学生')");
        registry.add("spring.datasource.url", fixture::url);
    }
    @AfterAll static void cleanup() throws SQLException { fixture.close(); }

    @Test
    void selectsDropsAndReselectsAcrossClassesWithLiveCountsAndNoGetSideEffects() throws Exception {
        course("FLOW", "DEMO_OPEN", 2, true);
        WebSession student = login("S004");
        String pick = pick("DEMO_OPEN", "FLOW", "01");
        assertSaved(post(student, pick, Map.of()));
        assertThat(student.get("/student/enrollments").body()).contains("FLOW测试课程");
        assertThat(post(student, pick, Map.of()).statusCode()).isEqualTo(409);
        assertThat(post(student, pick("DEMO_OPEN", "FLOW", "02"), Map.of()).statusCode()).isEqualTo(409);
        String drop = drop("DEMO_OPEN", "FLOW", "01");
        assertThat(student.get(drop).statusCode()).isEqualTo(200);
        assertThat(count("FLOW")).isEqualTo(1);
        assertSaved(post(student, drop, Map.of()));
        assertThat(count("FLOW")).isZero();
        assertSaved(post(student, pick("DEMO_OPEN", "FLOW", "02"), Map.of()));
        assertThat(scalar("SELECT COUNT(*) FROM dbo.enrollments WHERE course_code=N'FLOW' AND class_no=N'02'")).isEqualTo(1);
        assertThat(student.get(pick).statusCode()).isEqualTo(405);
        assertThat(count("FLOW")).isEqualTo(1);
    }

    @Test
    void twoActualHttpSessionsCompeteForTheLastSeatAndAReleasedSeatCanBeUsed() throws Exception {
        course("RACE", "DEMO_OPEN", 1, false);
        WebSession first = login("S004"), second = login("S005");
        String firstToken = token(first), secondToken = token(second), target = pick("DEMO_OPEN", "RACE", "01");
        var responses = together(() -> first.post(target, Map.of("_csrf", firstToken)), () -> second.post(target, Map.of("_csrf", secondToken)));
        assertThat(responses.stream().map(HttpResponse::statusCode).sorted().toList()).containsExactly(302, 409);
        assertThat(count("RACE")).isEqualTo(1);
        WebSession winner = responses.get(0).statusCode() == 302 ? first : second;
        WebSession loser = winner == first ? second : first;
        assertThat(loser.get("/student/classes").body()).contains("已满");
        assertSaved(post(winner, drop("DEMO_OPEN", "RACE", "01"), Map.of()));
        assertSaved(post(loser, target, Map.of()));
        assertThat(count("RACE")).isEqualTo(1);
    }

    @Test
    void sameStudentConcurrentlyChoosingTwoClassesGetsOnlyOneEnrollment() throws Exception {
        course("CROSS", "DEMO_OPEN", 3, true);
        WebSession first = login("S006"), second = login("S006");
        String one = token(first), two = token(second);
        var results = together(() -> first.post(pick("DEMO_OPEN", "CROSS", "01"), Map.of("_csrf", one)),
                () -> second.post(pick("DEMO_OPEN", "CROSS", "02"), Map.of("_csrf", two)));
        assertThat(results.stream().map(HttpResponse::statusCode).sorted().toList()).containsExactly(302, 409);
        assertThat(count("CROSS")).isEqualTo(1);
    }

    @Test
    void realEnrollmentAndAdministratorCapacityChangeCannotLeaveAnOverfullClass() throws Exception {
        for (int iteration = 0; iteration < 3; iteration++) {
            String code = "RESIZE" + iteration;
            course(code, "DEMO_OPEN", 2, false);
            execute("INSERT dbo.enrollments(student_no,term_code,course_code,class_no) VALUES(N'S003',N'DEMO_OPEN',N'" + code + "',N'01')");
            WebSession student = login("S004"), admin = login("admin");
            String token = token(student), editPath = "/admin/classes/DEMO_OPEN/" + code + "/01";
            String adminToken = WebSession.csrf(admin.get(editPath + "/edit"));
            var results = together(() -> student.post(pick("DEMO_OPEN", code, "01"), Map.of("_csrf", token)),
                    () -> admin.post(editPath, Map.of("termCode", "DEMO_OPEN", "courseCode", code, "classNo", "01", "teacherNo", "T001", "capacity", "1", "_csrf", adminToken)));
            int enrollStatus = results.get(0).statusCode(), resizeStatus = results.get(1).statusCode();
            assertThat((enrollStatus == 302 && resizeStatus == 400) || (enrollStatus == 409 && resizeStatus == 302)).isTrue();
            assertThat(count(code)).isLessThanOrEqualTo(scalar("SELECT capacity FROM dbo.teaching_classes WHERE course_code=N'" + code + "'"));
        }
    }

    @Test
    void futureAndClosedTermsRejectBothEnrollAndDropWithoutChangingRecords() throws Exception {
        term("E_FUTURE", "DATEADD(day,1,SYSDATETIME())", "DATEADD(day,2,SYSDATETIME())");
        term("E_CLOSED", "DATEADD(day,-2,SYSDATETIME())", "DATEADD(day,-1,SYSDATETIME())");
        for (String term : new String[]{"E_FUTURE", "E_CLOSED"}) {
            String code = term.equals("E_FUTURE") ? "FUTURE" : "CLOSED";
            course(code, term, 3, true);
            execute("INSERT dbo.enrollments(student_no,term_code,course_code,class_no) VALUES(N'S004',N'" + term + "',N'" + code + "',N'01')");
            assertThat(post(login("S005"), pick(term, code, "02"), Map.of()).statusCode()).isEqualTo(409);
            assertThat(post(login("S004"), drop(term, code, "01"), Map.of()).statusCode()).isEqualTo(409);
            assertThat(count(code)).isEqualTo(1);
        }
    }

    @Test
    void theSharedSqlWindowPolicyIncludesStartAndExcludesEndAtDatabasePrecision() throws Exception {
        term("E_BOUNDARY", "CAST('2026-12-28T12:00:00' AS datetime2(0))", "CAST('2026-12-28T13:00:00' AS datetime2(0))");
        LocalDateTime start = LocalDateTime.of(2026,12,28,12,0), end = start.plusHours(1);
        var times = List.of(start.minusNanos(100), start, end.minusNanos(100), end);
        var results = new ArrayList<Integer>();
        try (var connection = fixture.connect(); var statement = connection.prepareStatement("DECLARE @now datetime2(7)=?; SELECT CASE WHEN " + StudentEnrollmentMapper.OPEN_WINDOW + " THEN 1 ELSE 0 END FROM dbo.terms t WHERE term_code=N'E_BOUNDARY'")) {
            for (LocalDateTime time : times) {
                statement.setTimestamp(1, Timestamp.valueOf(time));
                try (var rows = statement.executeQuery()) { rows.next(); results.add(rows.getInt(1)); }
            }
        }
        assertThat(results).containsExactly(0,1,1,0);
    }

    @Test
    void anEnrollRequestAlreadyWaitingForALockIsRejectedAfterTheDeadline() throws Exception { queuedAcrossDeadline("WAIT_ENROLL", false); }

    @Test
    void aDropRequestAlreadyWaitingForALockPreservesItsRecordAfterTheDeadline() throws Exception { queuedAcrossDeadline("WAIT_DROP", true); }

    @Test
    void studentIdentityComesFromTheSessionAndOthersEnrollmentsAreNotVisibleOrDroppable() throws Exception {
        course("OWN", "DEMO_OPEN", 5, false);
        WebSession student = login("S003");
        assertSaved(post(student, pick("DEMO_OPEN", "OWN", "01"), Map.of("studentNo", "S001", "username", "S001", "role", "ADMIN")));
        assertThat(scalar("SELECT COUNT(*) FROM dbo.enrollments WHERE course_code=N'OWN' AND student_no=N'S003'")).isEqualTo(1);
        assertThat(login("S001").get("/student/enrollments").body()).doesNotContain("OWN测试课程");
        assertThat(post(login("S001"), drop("DEMO_OPEN", "DB101", "02"), Map.of("studentNo", "S002")).statusCode()).isEqualTo(404);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.enrollments WHERE student_no=N'S002' AND term_code=N'DEMO_OPEN' AND course_code=N'DB101' AND class_no=N'02'")).isEqualTo(1);
        assertThat(student.get(drop("DEMO_OPEN", "DB101", "02")).statusCode()).isEqualTo(404);
    }

    @Test
    void sameCourseCanBeSelectedInAnotherTermAndRecordedGradesSurviveReopenedWindows() throws Exception {
        term("E_SECOND", "DATEADD(day,-1,SYSDATETIME())", "DATEADD(day,1,SYSDATETIME())");
        execute("INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES(N'E_SECOND',N'DB101',N'01',N'T001',5)");
        assertSaved(post(login("S001"), pick("E_SECOND", "DB101", "01"), Map.of()));
        assertThat(scalar("SELECT COUNT(*) FROM dbo.enrollments WHERE student_no=N'S001' AND course_code=N'DB101'")).isEqualTo(3);
        course("GRADED", "DEMO_OPEN", 5, false);
        execute("INSERT dbo.enrollments(student_no,term_code,course_code,class_no,final_grade) VALUES(N'S004',N'DEMO_OPEN',N'GRADED',N'01',0),(N'S005',N'DEMO_OPEN',N'GRADED',N'01',100)");
        for (String id : new String[]{"S004", "S005"}) {
            var response = post(login(id), drop("DEMO_OPEN", "GRADED", "01"), Map.of());
            assertThat(response.statusCode()).isEqualTo(409);
            assertThat(response.body()).contains("已录入成绩的选课记录不能退课");
        }
        assertThat(count("GRADED")).isEqualTo(2);
    }

    @Test
    void outlinesExposeTitlesOnlyAndAnEmptyPersonalScheduleIsClear() throws Exception {
        WebSession empty = login("EMPTY");
        assertThat(empty.get("/student/enrollments").body()).contains("你还没有选课。");
        var outline = empty.get("/student/courses/DB101/outline");
        assertThat(outline.statusCode()).isEqualTo(200);
        assertThat(outline.body()).contains("关系模型与完整性", "SQL 查询基础")
                .doesNotContain("仅选课后可见", "https://learn.microsoft.com/sql/", "演示学生甲", "final_grade");
        assertThat(empty.get("/chapters/1").statusCode()).isEqualTo(403);
    }

    @Test
    void rejectsOtherRolesMissingCsrfMalformedKeysAndDeletedClasses() throws Exception {
        course("PERMISSIONS", "DEMO_OPEN", 5, false);
        String target = pick("DEMO_OPEN", "PERMISSIONS", "01");
        for (String username : new String[]{"admin", "T001"}) {
            WebSession other = login(username);
            String token = WebSession.csrf(other.get(username.equals("admin") ? "/admin" : "/teacher"));
            for (String path : new String[]{"/student/classes", "/student/enrollments", "/student/courses/DB101/outline"}) assertThat(other.get(path).statusCode()).isEqualTo(403);
            assertThat(other.post(target, Map.of("_csrf", token)).statusCode()).isEqualTo(403);
        }
        assertThat(browser().get("/student/classes").statusCode()).isEqualTo(302);
        WebSession student = login("EMPTY");
        assertThat(student.post(target, Map.of()).statusCode()).isEqualTo(403);
        assertThat(post(student, pick("x".repeat(21), "PERMISSIONS", "01"), Map.of()).statusCode()).isEqualTo(400);
        assertThat(post(student, pick("DEMO_OPEN", "PERMISSIONS", "UNKNOWN"), Map.of()).statusCode()).isEqualTo(404);
        assertThat(count("PERMISSIONS")).isZero();
    }

    private void queuedAcrossDeadline(String code, boolean dropping) throws Exception {
        WebSession student = login("S006");
        term(code, "DATEADD(day,-1,SYSDATETIME())", "DATEADD(second,4,CAST(SYSDATETIME() AS datetime2(0)))");
        course(code, code, 1, false);
        if (dropping) execute("INSERT dbo.enrollments(student_no,term_code,course_code,class_no) VALUES(N'S006',N'" + code + "',N'" + code + "',N'01')");
        String token = token(student), target = dropping ? drop(code,code,"01") : pick(code,code,"01");
        try (var pool = Executors.newSingleThreadExecutor(); var lock = fixture.connect(); var statement = lock.createStatement()) {
            lock.setAutoCommit(false);
            statement.executeQuery("SELECT capacity FROM dbo.teaching_classes WITH(UPDLOCK,HOLDLOCK) WHERE term_code=N'" + code + "' AND course_code=N'" + code + "' AND class_no=N'01'").close();
            int owner;
            try (var rows = statement.executeQuery("SELECT @@SPID")) { rows.next(); owner = rows.getInt(1); }
            var request = pool.submit(() -> student.post(target, Map.of("_csrf", token)));
            try {
                waitForSql("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE database_id=DB_ID() AND blocking_session_id=" + owner + " AND wait_type LIKE 'LCK_M_%'", Duration.ofSeconds(3));
                waitForSql("SELECT CASE WHEN SYSDATETIME() >= enrollment_ends_at THEN 1 ELSE 0 END FROM dbo.terms WHERE term_code=N'" + code + "'", Duration.ofSeconds(6));
            } finally { lock.commit(); }
            assertThat(request.get(10,TimeUnit.SECONDS).statusCode()).isEqualTo(409);
        }
        assertThat(count(code)).isEqualTo(dropping ? 1 : 0);
    }

    private static void waitForSql(String sql, Duration timeout) throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            if (scalar(sql) > 0) return;
            Thread.sleep(25);
        }
        throw new AssertionError("Database condition not reached before timeout: " + sql);
    }
    private static List<HttpResponse<String>> together(Callable<HttpResponse<String>> first, Callable<HttpResponse<String>> second) throws Exception {
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(() -> { ready.countDown(); start.await(); return first.call(); });
            var two = pool.submit(() -> { ready.countDown(); start.await(); return second.call(); });
            assertThat(ready.await(3,TimeUnit.SECONDS)).isTrue(); start.countDown();
            return List.of(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS));
        }
    }
    private WebSession login(String username) throws Exception {
        WebSession session = browser(); var form = session.get("/login");
        assertThat(session.post("/login",Map.of("username",username,"password","Demo@2026","_csrf",WebSession.csrf(form))).statusCode()).isEqualTo(302);
        return session;
    }
    private String token(WebSession browser) throws Exception { var page=browser.get("/student/classes"); assertThat(page.statusCode()).isEqualTo(200); return WebSession.csrf(page); }
    private HttpResponse<String> post(WebSession browser, String path, Map<String,String> fields) throws Exception {
        var values=new HashMap<>(fields); values.put("_csrf",token(browser)); return browser.post(path,values);
    }
    private WebSession browser() { return new WebSession("http://127.0.0.1:" + port); }
    private static String pick(String term,String course,String number) { return "/student/classes/"+term+"/"+course+"/"+number+"/enroll"; }
    private static String drop(String term,String course,String number) { return "/student/enrollments/"+term+"/"+course+"/"+number+"/drop"; }
    private static void assertSaved(HttpResponse<String> response) {
        assertThat(response.statusCode()).withFailMessage("Unexpected response %s: %.1000s",response.statusCode(),response.body()).isEqualTo(302);
        assertThat(URI.create(response.headers().firstValue("location").orElseThrow()).getPath()).isEqualTo("/student/enrollments");
    }
    private static void course(String code,String term,int capacity,boolean secondClass) throws Exception {
        execute("INSERT dbo.courses(course_code,title,introduction,responsible_teacher_no) VALUES(N'"+code+"',N'"+code+"测试课程',N'虚构测试课程',N'T001'); INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES(N'"+term+"',N'"+code+"',N'01',N'T001',"+capacity+")" + (secondClass ? "; INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES(N'"+term+"',N'"+code+"',N'02',N'T002',"+capacity+")" : ""));
    }
    private static void term(String code,String start,String end) throws Exception { execute("INSERT dbo.terms(term_code,title,enrollment_starts_at,enrollment_ends_at) VALUES(N'"+code+"',N'"+code+"测试学期',"+start+","+end+")"); }
    private static int count(String code) throws Exception { return scalar("SELECT COUNT(*) FROM dbo.enrollments WHERE course_code=N'"+code+"'"); }
    private static int scalar(String sql) throws Exception { try(var c=fixture.connect();var s=c.createStatement();var rows=s.executeQuery(sql)){rows.next();return rows.getInt(1);} }
    private static void execute(String sql) throws Exception { try(Connection c=fixture.connect();var s=c.createStatement()){s.execute(sql);} }
}
