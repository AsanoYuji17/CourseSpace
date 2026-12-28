-- All mutations are confined to Test-Browser.ps1's independent database.
INSERT dbo.accounts(username,password_hash,role)
SELECT v.username,a.password_hash,v.role FROM dbo.accounts a CROSS JOIN
(VALUES(N'BG_OWNER','TEACHER'),(N'BG_S1','STUDENT'),(N'BG_ZERO','STUDENT'),(N'BG_FULL','STUDENT'),(N'BG_S2','STUDENT'),(N'BG_EMPTY','STUDENT')) v(username,role)
WHERE a.username=N'T001';
INSERT dbo.teachers(teacher_no,display_name) VALUES(N'BG_OWNER',N'仅负责不授课教师');
INSERT dbo.students(student_no,display_name) VALUES(N'BG_S1',N'待录分学生'),(N'BG_ZERO',N'零分学生'),(N'BG_FULL',N'满分学生'),(N'BG_S2',N'另一班学生'),(N'BG_EMPTY',N'空课表学生');
INSERT dbo.courses(course_code,title,introduction,responsible_teacher_no) VALUES(N'BG_GRADES',N'教师名单与成绩测试',N'虚构成绩，录入后不可修改。',N'BG_OWNER'),(N'BG_SWITCH',N'授课交接测试',N'核对旧确认页提交权限。',N'BG_OWNER');
DECLARE @now datetime2(0)=SYSDATETIME();
INSERT dbo.terms(term_code,title,enrollment_starts_at,enrollment_ends_at) VALUES(N'BG_CLOSED',N'成绩演示结束学期',DATEADD(day,-2,@now),DATEADD(day,-1,@now));
INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES
(N'BG_CLOSED',N'BG_GRADES',N'01',N'T001',5),(N'BG_CLOSED',N'BG_GRADES',N'02',N'T002',5),
(N'BG_CLOSED',N'BG_SWITCH',N'01',N'T001',3),(N'DEMO_OPEN',N'BG_GRADES',N'01',N'T001',5),(N'BG_CLOSED',N'BG_SWITCH',N'EMPTY',N'T001',3);
INSERT dbo.enrollments(student_no,term_code,course_code,class_no,final_grade) VALUES
(N'BG_S1',N'BG_CLOSED',N'BG_GRADES',N'01',NULL),(N'BG_ZERO',N'BG_CLOSED',N'BG_GRADES',N'01',0),(N'BG_FULL',N'BG_CLOSED',N'BG_GRADES',N'01',100),
(N'BG_S2',N'BG_CLOSED',N'BG_GRADES',N'02',NULL),(N'BG_S1',N'DEMO_OPEN',N'BG_GRADES',N'01',NULL),(N'BG_S1',N'BG_CLOSED',N'BG_SWITCH',N'01',NULL);
