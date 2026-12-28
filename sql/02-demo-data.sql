-- Fictional identities only. BCrypt hash of the demonstration password Demo@2026.
-- Login is implemented in a later module; do not use these credentials with real data.
SET XACT_ABORT ON;
DECLARE @password_hash varchar(100) = '$2a$10$T//akWbcxK/JE81EZiuX/OgZm1ttMUiqrGd81b3rMIjomsMGzplsS';
INSERT INTO dbo.accounts (username, password_hash, role) VALUES
    (N'admin', @password_hash, 'ADMIN'),
    (N'T001', @password_hash, 'TEACHER'), (N'T002', @password_hash, 'TEACHER'),
    (N'S001', @password_hash, 'STUDENT'), (N'S002', @password_hash, 'STUDENT'),
    (N'S003', @password_hash, 'STUDENT');
INSERT INTO dbo.teachers (teacher_no, display_name) VALUES (N'T001', N'张老师'), (N'T002', N'李老师');
INSERT INTO dbo.students (student_no, display_name) VALUES
    (N'S001', N'演示学生甲'), (N'S002', N'演示学生乙'), (N'S003', N'演示学生丙');
INSERT INTO dbo.courses (course_code, title, introduction, responsible_teacher_no) VALUES
    (N'DB101', N'数据库原理', N'学习关系模型、SQL 查询与数据库完整性设计。', N'T001'),
    (N'JAVA101', N'Java 程序设计', N'学习面向对象编程、集合与 Java 应用开发。', N'T002');
DECLARE @now datetime2(0) = SYSDATETIME();
INSERT INTO dbo.terms (term_code, title, enrollment_starts_at, enrollment_ends_at) VALUES
    (N'DEMO_OPEN', N'演示学期（选课开放）', DATEADD(day, -7, @now), DATEADD(day, 30, @now)),
    (N'DEMO_CLOSED', N'演示学期（选课结束）', DATEADD(day, -180, @now), DATEADD(day, -90, @now));
INSERT INTO dbo.teaching_classes (term_code, course_code, class_no, teacher_no, capacity) VALUES
    (N'DEMO_OPEN', N'DB101', N'01', N'T001', 2),
    (N'DEMO_OPEN', N'DB101', N'02', N'T002', 3),
    (N'DEMO_OPEN', N'JAVA101', N'01', N'T002', 30),
    (N'DEMO_CLOSED', N'DB101', N'01', N'T001', 40);
INSERT INTO dbo.chapters (course_code, position, title, body, external_url) VALUES
    (N'DB101', 1, N'关系模型与完整性', N'仅选课后可见：关系模型的基本概念及主外键约束。', N'https://learn.microsoft.com/sql/'),
    (N'DB101', 2, N'SQL 查询基础', N'仅选课后可见：连接查询和聚合查询。', NULL),
    (N'JAVA101', 1, N'类与对象', N'仅选课后可见：封装、继承与多态。', NULL);
INSERT INTO dbo.enrollments (student_no, term_code, course_code, class_no, final_grade) VALUES
    (N'S001', N'DEMO_OPEN', N'DB101', N'01', NULL),
    (N'S002', N'DEMO_OPEN', N'DB101', N'02', NULL),
    (N'S001', N'DEMO_CLOSED', N'DB101', N'01', NULL),
    (N'S002', N'DEMO_CLOSED', N'DB101', N'01', 0),
    (N'S003', N'DEMO_CLOSED', N'DB101', N'01', 100);
