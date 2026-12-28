-- SQL Server 2016+. Run only in a fresh, explicitly selected database.
-- No GO separators: also executed as one JDBC batch by DatabaseTool and integration tests.
SET XACT_ABORT ON;
IF OBJECT_ID(N'dbo.accounts', N'U') IS NOT NULL
    THROW 50001, 'Schema already exists; refusing to overwrite.', 1;

CREATE TABLE dbo.accounts (
    username nvarchar(40) NOT NULL,
    password_hash varchar(100) NOT NULL,
    role varchar(10) NOT NULL,
    is_enabled bit NOT NULL CONSTRAINT DF_accounts_enabled DEFAULT 1,
    CONSTRAINT PK_accounts PRIMARY KEY (username),
    CONSTRAINT UQ_accounts_username_role UNIQUE (username, role),
    CONSTRAINT CK_accounts_role CHECK (role IN ('ADMIN', 'TEACHER', 'STUDENT')),
    CONSTRAINT CK_accounts_username CHECK (LEN(LTRIM(RTRIM(username))) > 0),
    CONSTRAINT CK_accounts_password CHECK (LEN(password_hash) >= 60)
);

CREATE TABLE dbo.teachers (
    teacher_no nvarchar(40) NOT NULL,
    display_name nvarchar(50) NOT NULL,
    account_role varchar(10) NOT NULL CONSTRAINT DF_teachers_role DEFAULT 'TEACHER',
    CONSTRAINT PK_teachers PRIMARY KEY (teacher_no),
    CONSTRAINT CK_teachers_role CHECK (account_role = 'TEACHER'),
    CONSTRAINT CK_teachers_name CHECK (LEN(LTRIM(RTRIM(display_name))) > 0),
    CONSTRAINT FK_teachers_accounts FOREIGN KEY (teacher_no, account_role)
        REFERENCES dbo.accounts (username, role)
);

CREATE TABLE dbo.students (
    student_no nvarchar(40) NOT NULL,
    display_name nvarchar(50) NOT NULL,
    account_role varchar(10) NOT NULL CONSTRAINT DF_students_role DEFAULT 'STUDENT',
    CONSTRAINT PK_students PRIMARY KEY (student_no),
    CONSTRAINT CK_students_role CHECK (account_role = 'STUDENT'),
    CONSTRAINT CK_students_name CHECK (LEN(LTRIM(RTRIM(display_name))) > 0),
    CONSTRAINT FK_students_accounts FOREIGN KEY (student_no, account_role)
        REFERENCES dbo.accounts (username, role)
);

CREATE TABLE dbo.courses (
    course_code nvarchar(20) NOT NULL,
    title nvarchar(100) NOT NULL,
    introduction nvarchar(2000) NOT NULL,
    responsible_teacher_no nvarchar(40) NOT NULL,
    CONSTRAINT PK_courses PRIMARY KEY (course_code),
    CONSTRAINT CK_courses_title CHECK (LEN(LTRIM(RTRIM(title))) > 0),
    CONSTRAINT FK_courses_responsible_teacher FOREIGN KEY (responsible_teacher_no)
        REFERENCES dbo.teachers (teacher_no)
);

CREATE TABLE dbo.terms (
    term_code nvarchar(20) NOT NULL,
    title nvarchar(100) NOT NULL,
    enrollment_starts_at datetime2(0) NOT NULL,
    enrollment_ends_at datetime2(0) NOT NULL,
    CONSTRAINT PK_terms PRIMARY KEY (term_code),
    CONSTRAINT CK_terms_title CHECK (LEN(LTRIM(RTRIM(title))) > 0),
    CONSTRAINT CK_terms_enrollment_window CHECK (enrollment_starts_at < enrollment_ends_at)
);

CREATE TABLE dbo.teaching_classes (
    term_code nvarchar(20) NOT NULL,
    course_code nvarchar(20) NOT NULL,
    class_no nvarchar(10) NOT NULL,
    teacher_no nvarchar(40) NOT NULL,
    capacity int NOT NULL,
    CONSTRAINT PK_teaching_classes PRIMARY KEY (term_code, course_code, class_no),
    CONSTRAINT CK_teaching_classes_no CHECK (LEN(LTRIM(RTRIM(class_no))) > 0),
    CONSTRAINT CK_teaching_classes_capacity CHECK (capacity > 0),
    CONSTRAINT FK_teaching_classes_terms FOREIGN KEY (term_code) REFERENCES dbo.terms (term_code),
    CONSTRAINT FK_teaching_classes_courses FOREIGN KEY (course_code) REFERENCES dbo.courses (course_code),
    CONSTRAINT FK_teaching_classes_teachers FOREIGN KEY (teacher_no) REFERENCES dbo.teachers (teacher_no)
);

CREATE TABLE dbo.chapters (
    chapter_id bigint IDENTITY(1,1) NOT NULL,
    course_code nvarchar(20) NOT NULL,
    position int NOT NULL,
    title nvarchar(200) NOT NULL,
    body nvarchar(max) NOT NULL,
    external_url nvarchar(2000) NULL,
    CONSTRAINT PK_chapters PRIMARY KEY (chapter_id),
    CONSTRAINT UQ_chapters_course_position UNIQUE (course_code, position),
    CONSTRAINT CK_chapters_position CHECK (position > 0),
    CONSTRAINT CK_chapters_title CHECK (LEN(LTRIM(RTRIM(title))) > 0),
    CONSTRAINT FK_chapters_courses FOREIGN KEY (course_code) REFERENCES dbo.courses (course_code)
);

CREATE TABLE dbo.enrollments (
    student_no nvarchar(40) NOT NULL,
    term_code nvarchar(20) NOT NULL,
    course_code nvarchar(20) NOT NULL,
    class_no nvarchar(10) NOT NULL,
    enrolled_at datetime2(0) NOT NULL CONSTRAINT DF_enrollments_time DEFAULT SYSDATETIME(),
    final_grade int NULL,
    CONSTRAINT PK_enrollments PRIMARY KEY (student_no, term_code, course_code),
    CONSTRAINT CK_enrollments_grade CHECK (final_grade IS NULL OR final_grade BETWEEN 0 AND 100),
    CONSTRAINT FK_enrollments_students FOREIGN KEY (student_no) REFERENCES dbo.students (student_no),
    CONSTRAINT FK_enrollments_classes FOREIGN KEY (term_code, course_code, class_no)
        REFERENCES dbo.teaching_classes (term_code, course_code, class_no)
);

CREATE INDEX IX_enrollments_class ON dbo.enrollments (term_code, course_code, class_no);
CREATE INDEX IX_teaching_classes_teacher ON dbo.teaching_classes (teacher_no);
CREATE INDEX IX_courses_responsible_teacher ON dbo.courses (responsible_teacher_no);
