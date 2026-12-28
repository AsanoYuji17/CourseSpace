-- Only used in the exclusive browser-test database, never in the demo database.
INSERT dbo.accounts(username,password_hash,role)
SELECT v.username,a.password_hash,v.role FROM dbo.accounts a CROSS JOIN
(VALUES(N'BC_OWNER','TEACHER'),(N'BC_NEXT','TEACHER'),(N'BC_S1','STUDENT'),(N'BC_S2','STUDENT'),(N'BC_S3','STUDENT')) v(username,role)
WHERE a.username=N'T001';
INSERT dbo.teachers(teacher_no,display_name) VALUES(N'BC_OWNER',N'浏览器课程负责人'),(N'BC_NEXT',N'浏览器接任负责人');
INSERT dbo.students(student_no,display_name) VALUES(N'BC_S1',N'内容学生甲'),(N'BC_S2',N'内容学生乙'),(N'BC_S3',N'内容未选课学生');
INSERT dbo.courses(course_code,title,introduction,responsible_teacher_no) VALUES(N'BC_CONTENT',N'共享教学内容测试',N'两个教学班共享同一份章节，负责人无需授课。',N'BC_OWNER');
INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES(N'DEMO_OPEN',N'BC_CONTENT',N'01',N'T001',5),(N'DEMO_OPEN',N'BC_CONTENT',N'02',N'T002',5);
INSERT dbo.enrollments(student_no,term_code,course_code,class_no) VALUES(N'BC_S1',N'DEMO_OPEN',N'BC_CONTENT',N'01'),(N'BC_S2',N'DEMO_OPEN',N'BC_CONTENT',N'02');
INSERT dbo.chapters(course_code,position,title,body,external_url) VALUES(N'BC_CONTENT',1,N'共享课程第一章',N'仅选课可读：两个教学班共用的中文正文。',N'https://example.com/shared');
