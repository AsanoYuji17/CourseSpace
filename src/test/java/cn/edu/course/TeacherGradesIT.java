package cn.edu.course;

import cn.edu.course.grading.GradeMapper;
import java.net.http.HttpResponse;
import java.sql.SQLException;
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
class TeacherGradesIT {
    private static final SqlServerTestDatabase fixture = new SqlServerTestDatabase();
    @LocalServerPort int port;
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) throws Exception {
        fixture.initialize();
        execute("INSERT dbo.accounts(username,password_hash,role) SELECT N'T003',password_hash,'TEACHER' FROM dbo.accounts WHERE username=N'T001'; INSERT dbo.teachers(teacher_no,display_name) VALUES(N'T003',N'仅负责不授课教师'); INSERT dbo.accounts(username,password_hash,role) SELECT N'EMPTY',password_hash,'STUDENT' FROM dbo.accounts WHERE username=N'S001'; INSERT dbo.students(student_no,display_name) VALUES(N'EMPTY',N'无选课学生')");
        registry.add("spring.datasource.url", fixture::url);
    }
    @AfterAll static void cleanup() throws SQLException { fixture.close(); }

    @Test
    void teachersSeeOnlyAssignedClassesWithCountsAndTheirOwnStudents() throws Exception {
        course("GROSTER", "DEMO_CLOSED");
        WebSession one = login("T001"), two = login("T002"), owner = login("T003");
        assertThat(one.get("/teacher/classes").body()).contains("GROSTER课程", "选退课已截止，可录分");
        var first = one.get(roster("DEMO_CLOSED", "GROSTER", "01"));
        assertThat(first.statusCode()).isEqualTo(200);
        assertThat(first.body()).contains("容量 <span>5</span>，已选 <span>2</span>，剩余 <span>3</span>", "演示学生甲", "演示学生乙", "未录入").doesNotContain("演示学生丙");
        assertThat(two.get(roster("DEMO_CLOSED", "GROSTER", "02")).body()).contains("演示学生丙").doesNotContain("演示学生甲", "演示学生乙");
        denied(one.get(roster("DEMO_CLOSED", "GROSTER", "02")));
        denied(two.get(roster("DEMO_CLOSED", "GROSTER", "01")));
        assertThat(owner.get("/teacher/classes").body()).contains("暂无本人授课的教学班").doesNotContain("GROSTER课程");
        denied(owner.get(roster("DEMO_CLOSED", "GROSTER", "01")));
    }

    @Test
    void confirmationDoesNotWriteAndFinalSubmissionPreservesZeroHundredAndNull() throws Exception {
        course("GBOUNDS", "DEMO_CLOSED"); WebSession teacher = login("T001");
        String zero = grade("DEMO_CLOSED", "GBOUNDS", "01", "S001"), full = grade("DEMO_CLOSED", "GBOUNDS", "01", "S002");
        assertThat(teacher.get(zero).statusCode()).isEqualTo(200);
        var confirmation = post(teacher, zero + "/confirm", Map.of("grade", "0"));
        assertThat(confirmation.statusCode()).isEqualTo(200);
        assertThat(confirmation.body()).contains("核对最终成绩", "演示学生甲", "S001", "id=\"confirmed-grade\">0</span>");
        assertThat(ungraded("GBOUNDS")).isEqualTo(3);
        saved(post(teacher, zero, Map.of("grade", "0")));
        saved(post(teacher, full, Map.of("grade", "100")));
        var roster = teacher.get(roster("DEMO_CLOSED", "GBOUNDS", "01"));
        assertThat(roster.body()).contains("<td>0</td>", "<td>100</td>", "已录入，不可修改").doesNotContain("录入最终成绩</a>");
        assertThat(ungraded("GBOUNDS")).isEqualTo(1);
        assertThat(login("S001").get("/student/grades").body()).contains("GBOUNDS课程", "<td>0</td>");
        assertThat(login("S002").get("/student/grades").body()).contains("GBOUNDS课程", "<td>100</td>");
        assertThat(login("S003").get("/student/grades").body()).contains("GBOUNDS课程", "未录入");
        assertThat(login("S002").get("/student/grades").headers().firstValue("cache-control")).contains("no-store");
    }

    @Test
    void rejectsInvalidRawScoresBeforeSqlServerCanTruncateThem() throws Exception {
        course("GINVALID", "DEMO_CLOSED"); WebSession teacher = login("T001"); String target = grade("DEMO_CLOSED", "GINVALID", "01", "S001");
        for (String invalid : new String[]{"", " ", "-1", "101", "1.5", "100.0", "0.0", "1e2", "NaN", "+1", "１２", "2147483648", "0;UPDATE dbo.enrollments SET final_grade=0"}) {
            assertThat(post(teacher, target + "/confirm", Map.of("grade", invalid)).statusCode()).isEqualTo(400);
            assertThat(post(teacher, target, Map.of("grade", invalid)).statusCode()).isEqualTo(400);
        }
        assertThat(post(teacher, target, Map.of()).statusCode()).isEqualTo(400);
        assertThat(ungraded("GINVALID")).isEqualTo(3);
    }

    @Test
    void repeatedAndConcurrentFinalSubmissionsCannotOverwriteAnyGrade() throws Exception {
        course("GONCE", "DEMO_CLOSED"); String target = grade("DEMO_CLOSED", "GONCE", "01", "S001");
        WebSession first = login("T001"), second = login("T001");
        var a = fields(first, Map.of("grade", "0")); var b = fields(second, Map.of("grade", "100"));
        var results = together(() -> first.post(target, a), () -> second.post(target, b));
        assertThat(results.stream().map(HttpResponse::statusCode).sorted().toList()).containsExactly(302,409);
        int stored = scalar("SELECT final_grade FROM dbo.enrollments WHERE course_code=N'GONCE' AND student_no=N'S001'");
        assertThat(stored).isEqualTo(results.get(0).statusCode() == 302 ? 0 : 100);
        assertThat(post(first, target, Map.of("grade", "50")).statusCode()).isEqualTo(409);
        assertThat(post(first, target + "/confirm", Map.of("grade", "50")).statusCode()).isEqualTo(409);
        assertThat(first.get(target).statusCode()).isEqualTo(409);
        assertThat(scalar("SELECT final_grade FROM dbo.enrollments WHERE course_code=N'GONCE' AND student_no=N'S001'")).isEqualTo(stored);
    }

    @Test
    void onlyCurrentInstructorCanGradeTheActualClassEnrollment() throws Exception {
        course("GSCOPE", "DEMO_CLOSED"); String target = grade("DEMO_CLOSED", "GSCOPE", "02", "S003");
        for (String user : new String[]{"T001", "T003"}) {
            WebSession other = login(user); denied(other.get(target)); denied(post(other, target + "/confirm", Map.of("grade", "75"))); denied(post(other, target, Map.of("grade", "75")));
        }
        WebSession teacher = login("T001");
        assertThat(post(teacher, grade("DEMO_CLOSED", "GSCOPE", "01", "S003"), Map.of("grade", "75")).statusCode()).isEqualTo(404);
        assertThat(post(teacher, grade("DEMO_CLOSED", "GSCOPE", "01", "EMPTY"), Map.of("grade", "75")).statusCode()).isEqualTo(404);
        saved(post(teacher, grade("DEMO_CLOSED", "GSCOPE", "01", "S001"), Map.of("grade", "75", "studentNo", "S003", "teacherNo", "T002")));
        assertThat(ungraded("GSCOPE")).isEqualTo(2);
        assertThat(scalar("SELECT final_grade FROM dbo.enrollments WHERE course_code=N'GSCOPE' AND student_no=N'S001'")).isEqualTo(75);
    }

    @Test
    void futureAndOpenTermsRejectFormsConfirmationAndDirectFinalWrites() throws Exception {
        execute("INSERT dbo.terms(term_code,title,enrollment_starts_at,enrollment_ends_at) VALUES(N'G_FUTURE',N'未来学期',DATEADD(day,1,SYSDATETIME()),DATEADD(day,2,SYSDATETIME()))");
        WebSession teacher = login("T001");
        for (String term : new String[]{"DEMO_OPEN", "G_FUTURE"}) {
            String code = term.equals("DEMO_OPEN") ? "GOPEN" : "GFUTURE"; course(code, term);
            assertThat(teacher.get(roster(term,code,"01")).body()).contains("暂未开放录分").doesNotContain("录入最终成绩</a>");
            String target = grade(term, code, "01", "S001");
            assertThat(teacher.get(target).statusCode()).isEqualTo(409);
            assertThat(post(teacher, target + "/confirm", Map.of("grade", "60")).statusCode()).isEqualTo(409);
            assertThat(post(teacher, target, Map.of("grade", "60")).statusCode()).isEqualTo(409);
            assertThat(ungraded(code)).isEqualTo(3);
        }
    }

    @Test
    void gradeWindowIncludesExactCutoffAtDatabasePrecision() throws Exception {
        String cutoff = "2026-12-28T12:00:00";
        for (String[] test : new String[][]{{"DATEADD(nanosecond,-100,CAST('"+cutoff+"' AS datetime2(7)))", "0"}, {"CAST('"+cutoff+"' AS datetime2(7))", "1"}, {"DATEADD(nanosecond,100,CAST('"+cutoff+"' AS datetime2(7)))", "1"}}) {
            assertThat(scalar("DECLARE @now datetime2(7)="+test[0]+"; SELECT CASE WHEN "+GradeMapper.GRADE_WINDOW+" THEN 1 ELSE 0 END FROM (SELECT CAST('"+cutoff+"' AS datetime2(0)) AS enrollment_ends_at) t")).isEqualTo(Integer.parseInt(test[1]));
        }
    }

    @Test
    void sameSessionLosesRosterAndGradeRightsWhenInstructorChanges() throws Exception {
        course("GREASSIGN", "DEMO_CLOSED"); String target = grade("DEMO_CLOSED","GREASSIGN","01","S001");
        WebSession old = login("T001"), next = login("T002"), admin = login("admin");
        assertThat(post(old,target+"/confirm",Map.of("grade","88")).statusCode()).isEqualTo(200);
        saved(post(admin, "/admin/classes/DEMO_CLOSED/GREASSIGN/01", Map.of("termCode","DEMO_CLOSED","courseCode","GREASSIGN","classNo","01","teacherNo","T002","capacity","5")));
        denied(old.get(roster("DEMO_CLOSED","GREASSIGN","01"))); denied(post(old,target,Map.of("grade","88")));
        saved(post(next,target,Map.of("grade","88")));
    }

    @Test
    void queuedWritesRecheckInstructorAndReopenedTermAfterDatabaseLockWaits() throws Exception {
        queuedRecheck("GWAITTEACH", false);
        queuedRecheck("GWAITTIME", true);
    }

    @Test
    void aDroppedEnrollmentCannotBeGradedFromAnOldConfirmation() throws Exception {
        execute("INSERT dbo.terms(term_code,title,enrollment_starts_at,enrollment_ends_at) VALUES(N'G_DROPTERM',N'退课测试',DATEADD(day,-2,SYSDATETIME()),DATEADD(day,-1,SYSDATETIME()))");
        course("GDROPPED", "G_DROPTERM"); String target=grade("G_DROPTERM","GDROPPED","01","S001"); WebSession teacher=login("T001"), admin=login("admin");
        assertThat(post(teacher,target+"/confirm",Map.of("grade","70")).statusCode()).isEqualTo(200);
        var now=java.time.LocalDateTime.now().withNano(0);
        saved(post(admin,"/admin/terms/G_DROPTERM",Map.of("code","G_DROPTERM","name","退课测试","startsAt",now.minusDays(2).toString(),"endsAt",now.plusDays(1).toString())));
        saved(post(login("S001"), "/student/enrollments/G_DROPTERM/GDROPPED/01/drop", Map.of()));
        saved(post(admin,"/admin/terms/G_DROPTERM",Map.of("code","G_DROPTERM","name","退课测试","startsAt",now.minusDays(2).toString(),"endsAt",now.minusHours(1).toString())));
        assertThat(post(teacher,target,Map.of("grade","70")).statusCode()).isEqualTo(404);
        assertThat(scalar("SELECT COUNT(*) FROM dbo.enrollments WHERE course_code=N'GDROPPED' AND student_no=N'S001'")).isZero();
    }

    @Test
    void studentGradeQueriesCannotSelectOtherStudentsAndEmptySchedulesAreClear() throws Exception {
        course("GPRIVATE", "DEMO_CLOSED");
        execute("UPDATE dbo.enrollments SET final_grade=91 WHERE course_code=N'GPRIVATE' AND student_no=N'S001'; UPDATE dbo.enrollments SET final_grade=42 WHERE course_code=N'GPRIVATE' AND student_no=N'S002'");
        WebSession one=login("S001"), empty=login("EMPTY");
        assertThat(one.get("/student/grades?studentNo=S002&student=S002").body()).contains("GPRIVATE课程", "<td>91</td>").doesNotContain("<td>42</td>", "演示学生乙");
        assertThat(empty.get("/student/grades?studentNo=S001").body()).contains("你还没有选课，暂无成绩记录").doesNotContain("GPRIVATE课程");
        assertThat(one.get("/student/grades/S002").statusCode()).isEqualTo(404);
        assertThat(one.get("/teacher/classes").statusCode()).isEqualTo(403);
    }

    @Test
    void rolesCsrfAndMalformedIdentifiersAreRejectedWithoutChangingGrades() throws Exception {
        course("GFILTER", "DEMO_CLOSED"); String target=grade("DEMO_CLOSED","GFILTER","01","S001");
        WebSession teacher=login("T001");
        for(String path:new String[]{target,target+"/confirm"}) assertThat(teacher.post(path,Map.of("grade","50")).statusCode()).isEqualTo(403);
        for(String user:new String[]{"admin","S001"}) {
            WebSession session=login(user);
            assertThat(session.get(roster("DEMO_CLOSED","GFILTER","01")).statusCode()).isEqualTo(403);
            assertThat(post(session,target,Map.of("grade","50")).statusCode()).isEqualTo(403);
        }
        assertThat(login("T001").get("/student/grades").statusCode()).isEqualTo(403);
        assertThat(login("admin").get("/student/grades").statusCode()).isEqualTo(403);
        assertThat(browser().get("/student/grades").statusCode()).isEqualTo(302);
        assertThat(post(teacher,grade("x".repeat(21),"GFILTER","01","S001"),Map.of("grade","50")).statusCode()).isEqualTo(400);
        assertThat(ungraded("GFILTER")).isEqualTo(3);
    }

    private void queuedRecheck(String code,boolean changeTime) throws Exception {
        execute("INSERT dbo.terms(term_code,title,enrollment_starts_at,enrollment_ends_at) VALUES(N'"+code+"',N'等待测试',DATEADD(day,-2,SYSDATETIME()),DATEADD(day,-1,SYSDATETIME()))");
        course(code,code); WebSession teacher=login("T001"); String target=grade(code,code,"01","S001"); var fields=fields(teacher,Map.of("grade","80"));
        try(var pool=Executors.newSingleThreadExecutor();var lock=fixture.connect();var statement=lock.createStatement()) {
            lock.setAutoCommit(false);
            statement.executeUpdate(changeTime ? "UPDATE dbo.terms SET enrollment_ends_at=DATEADD(day,1,SYSDATETIME()) WHERE term_code=N'"+code+"'" : "UPDATE dbo.teaching_classes SET teacher_no=N'T002' WHERE term_code=N'"+code+"' AND course_code=N'"+code+"' AND class_no=N'01'");
            int blocker;try(var rows=statement.executeQuery("SELECT @@SPID")){rows.next();blocker=rows.getInt(1);}
            var pending=pool.submit(()->teacher.post(target,fields));
            try {
                long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(8);
                while(scalar("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id="+blocker+" AND wait_type LIKE 'LCK_M_%'")==0) { if(System.nanoTime()>deadline)throw new AssertionError("Expected real grade HTTP request to wait on SQL lock");Thread.sleep(25); }
            } finally { lock.commit(); }
            assertThat(pending.get(10,TimeUnit.SECONDS).statusCode()).isEqualTo(changeTime?409:403);
        }
        assertThat(ungraded(code)).isEqualTo(3);
    }
    private static List<HttpResponse<String>> together(Callable<HttpResponse<String>> a,Callable<HttpResponse<String>> b)throws Exception{
        var ready=new CountDownLatch(2);var start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var one=pool.submit(()->{ready.countDown();start.await();return a.call();});var two=pool.submit(()->{ready.countDown();start.await();return b.call();});
            assertThat(ready.await(3,TimeUnit.SECONDS)).isTrue();start.countDown();return List.of(one.get(15,TimeUnit.SECONDS),two.get(15,TimeUnit.SECONDS));
        }
    }
    private WebSession browser(){return new WebSession("http://127.0.0.1:"+port);}
    private WebSession login(String name)throws Exception{var session=browser();saved(session.post("/login",Map.of("username",name,"password","Demo@2026","_csrf",WebSession.csrf(session.get("/login")))));return session;}
    private Map<String,String> fields(WebSession session,Map<String,String> values)throws Exception{var result=new HashMap<>(values);result.put("_csrf",WebSession.csrf(session.get("/courses")));return result;}
    private HttpResponse<String> post(WebSession session,String path,Map<String,String> values)throws Exception{return session.post(path,fields(session,values));}
    private static void saved(HttpResponse<String> response){assertThat(response.statusCode()).withFailMessage("Unexpected %s: %.800s",response.statusCode(),response.body()).isEqualTo(302);}
    private static void denied(HttpResponse<String> response){assertThat(response.statusCode()).isEqualTo(403);assertThat(response.body()).contains("退出登录").doesNotContain("演示学生甲","演示学生乙","演示学生丙");}
    private static String roster(String term,String course,String number){return "/teacher/classes/"+term+"/"+course+"/"+number;}
    private static String grade(String term,String course,String number,String student){return roster(term,course,number)+"/students/"+student+"/grade";}
    private static void course(String code,String term)throws Exception{execute("INSERT dbo.courses(course_code,title,introduction,responsible_teacher_no) VALUES(N'"+code+"',N'"+code+"课程',N'虚构成绩测试',N'T003'); INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES(N'"+term+"',N'"+code+"',N'01',N'T001',5),(N'"+term+"',N'"+code+"',N'02',N'T002',5); INSERT dbo.enrollments(student_no,term_code,course_code,class_no) VALUES(N'S001',N'"+term+"',N'"+code+"',N'01'),(N'S002',N'"+term+"',N'"+code+"',N'01'),(N'S003',N'"+term+"',N'"+code+"',N'02')");}
    private static int ungraded(String code)throws Exception{return scalar("SELECT COUNT(*) FROM dbo.enrollments WHERE course_code=N'"+code+"' AND final_grade IS NULL");}
    private static int scalar(String sql)throws Exception{try(var c=fixture.connect();var s=c.createStatement();var r=s.executeQuery(sql)){r.next();return r.getInt(1);}}
    private static void execute(String sql)throws Exception{try(var c=fixture.connect();var s=c.createStatement()){s.execute(sql);}}
}
