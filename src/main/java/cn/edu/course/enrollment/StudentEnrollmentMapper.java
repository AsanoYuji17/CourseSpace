package cn.edu.course.enrollment;

import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface StudentEnrollmentMapper {
    String NOW = "DECLARE @now datetime2(7)=SYSDATETIME(); ";
    String OPEN_WINDOW = "@now >= t.enrollment_starts_at AND @now < t.enrollment_ends_at";
    String CLASS_ROWS = """
            SELECT tc.term_code,tc.course_code,tc.class_no,t.title AS term_name,c.title AS course_name,
                   c.introduction,teacher.display_name AS teacher_name,tc.capacity,
                   (SELECT COUNT(*) FROM dbo.enrollments counted WHERE counted.term_code=tc.term_code AND counted.course_code=tc.course_code AND counted.class_no=tc.class_no) AS enrolled_count,
                   t.enrollment_starts_at AS starts_at,t.enrollment_ends_at AS ends_at,
            """ + "CAST(CASE WHEN " + OPEN_WINDOW + " THEN 1 ELSE 0 END AS bit) AS window_open," + """
                   e.class_no AS selected_class_no,
                   CAST(CASE WHEN e.class_no=tc.class_no THEN 1 ELSE 0 END AS bit) AS selected_here,
                   CAST(CASE WHEN e.final_grade IS NOT NULL THEN 1 ELSE 0 END AS bit) AS has_grade
            FROM dbo.teaching_classes tc
            JOIN dbo.terms t ON t.term_code=tc.term_code JOIN dbo.courses c ON c.course_code=tc.course_code
            JOIN dbo.teachers teacher ON teacher.teacher_no=tc.teacher_no
            LEFT JOIN dbo.enrollments e ON e.student_no=#{student} AND e.term_code=tc.term_code AND e.course_code=tc.course_code
            """;

    @Select(NOW + CLASS_ROWS + " ORDER BY t.enrollment_starts_at DESC,tc.course_code,tc.class_no")
    List<EnrollmentRows.ClassRow> available(String student);
    @Select(NOW + CLASS_ROWS + " WHERE e.class_no=tc.class_no ORDER BY t.enrollment_starts_at DESC,tc.course_code,tc.class_no")
    List<EnrollmentRows.ClassRow> mine(String student);
    @Select(NOW + CLASS_ROWS + " WHERE e.class_no=tc.class_no AND tc.term_code=#{term} AND tc.course_code=#{course} AND tc.class_no=#{number}")
    EnrollmentRows.ClassRow ownClass(@Param("student") String student, @Param("term") String term, @Param("course") String course, @Param("number") String number);

    // Shared term lock keeps administrators from changing its window halfway through this transaction.
    @Select("SELECT term_code FROM dbo.terms WITH (HOLDLOCK) WHERE term_code=#{term}")
    String lockTerm(String term);
    @Select("SELECT student_no FROM dbo.students WITH (UPDLOCK,HOLDLOCK) WHERE student_no=#{student}")
    String lockStudent(String student);
    @Select(NOW + "SELECT CASE WHEN " + OPEN_WINDOW + " THEN 1 ELSE 0 END FROM dbo.terms t WHERE term_code=#{term}")
    Integer windowOpen(String term);
    @Select("SELECT class_no,CAST(CASE WHEN final_grade IS NOT NULL THEN 1 ELSE 0 END AS bit) AS has_grade FROM dbo.enrollments WHERE student_no=#{student} AND term_code=#{term} AND course_code=#{course}")
    EnrollmentRows.Existing existing(@Param("student") String student, @Param("term") String term, @Param("course") String course);

    // The clock is sampled inside the write statement, after every potentially blocking lock acquisition.
    @Insert(NOW + "INSERT dbo.enrollments(student_no,term_code,course_code,class_no,enrolled_at) "
            + "SELECT #{student},#{term},#{course},#{number},@now FROM dbo.terms t WHERE t.term_code=#{term} AND " + OPEN_WINDOW)
    int enrollWhenOpen(@Param("student") String student, @Param("term") String term, @Param("course") String course, @Param("number") String number);
    @Delete(NOW + "DELETE e FROM dbo.enrollments e JOIN dbo.terms t ON t.term_code=e.term_code "
            + "WHERE e.student_no=#{student} AND e.term_code=#{term} AND e.course_code=#{course} AND e.class_no=#{number} AND e.final_grade IS NULL AND " + OPEN_WINDOW)
    int dropWhenOpen(@Param("student") String student, @Param("term") String term, @Param("course") String course, @Param("number") String number);

    @Select("SELECT course_code,title,introduction FROM dbo.courses WHERE course_code=#{course}")
    EnrollmentRows.CourseOutline course(String course);
    @Select("SELECT position,title FROM dbo.chapters WHERE course_code=#{course} ORDER BY position")
    List<EnrollmentRows.ChapterTitle> outline(String course);
}
