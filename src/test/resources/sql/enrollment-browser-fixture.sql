-- Exclusive browser test database only, executed after the previous modules' regression checks.
INSERT dbo.accounts(username,password_hash,role)
SELECT added.code,a.password_hash,'STUDENT' FROM dbo.accounts a
CROSS JOIN (VALUES(N'S004'),(N'S005')) added(code) WHERE a.username=N'S001';
INSERT dbo.students(student_no,display_name) VALUES(N'S004',N'浏览器学生四'),(N'S005',N'浏览器学生五');
INSERT dbo.terms(term_code,title,enrollment_starts_at,enrollment_ends_at) VALUES
(N'B_OPEN',N'浏览器开放学期',DATEADD(day,-1,SYSDATETIME()),DATEADD(day,1,SYSDATETIME())),
(N'B_FUTURE',N'浏览器未开始学期',DATEADD(day,1,SYSDATETIME()),DATEADD(day,2,SYSDATETIME()));
INSERT dbo.courses(course_code,title,introduction,responsible_teacher_no) VALUES
(N'B_FLOW',N'浏览器选课课程',N'演示选课、退课及改选教学班。',N'T001'),
(N'B_RACE',N'浏览器抢课课程',N'两位学生竞争最后一个名额。',N'T001'),
(N'B_CLOSED',N'浏览器截止课程',N'选退课已截止。',N'T002'),
(N'B_FUTURE',N'浏览器未来课程',N'选退课尚未开始。',N'T002');
INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES
(N'B_OPEN',N'B_FLOW',N'01',N'T001',2),(N'B_OPEN',N'B_FLOW',N'02',N'T002',2),
(N'B_OPEN',N'B_RACE',N'01',N'T001',1),(N'DEMO_CLOSED',N'B_CLOSED',N'01',N'T002',3),
(N'B_FUTURE',N'B_FUTURE',N'01',N'T002',3);
