package cn.edu.course.grading;

import cn.edu.course.teaching.TeachingClassKey;
import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface GradeMapper {
    String NOW = "DECLARE @now datetime2(7)=SYSDATETIME(); ";
    String GRADE_WINDOW = "@now >= t.enrollment_ends_at";
    String CLASS_ROWS = """
            SELECT tc.term_code,tc.course_code,tc.class_no,t.title AS term_name,c.title AS course_name,
                   teacher.display_name AS teacher_name,tc.capacity,
                   (SELECT COUNT(*) FROM dbo.enrollments e WHERE e.term_code=tc.term_code AND e.course_code=tc.course_code AND e.class_no=tc.class_no) AS enrolled_count,
                   t.enrollment_ends_at AS ends_at,
            """ + "CAST(CASE WHEN " + GRADE_WINDOW + " THEN 1 ELSE 0 END AS bit) AS can_grade " + """
            FROM dbo.teaching_classes tc JOIN dbo.terms t ON t.term_code=tc.term_code
            JOIN dbo.courses c ON c.course_code=tc.course_code JOIN dbo.teachers teacher ON teacher.teacher_no=tc.teacher_no
            WHERE tc.teacher_no=#{actor}
            """;
    String KEY = "tc.term_code=#{key.termCode} AND tc.course_code=#{key.courseCode} AND tc.class_no=#{key.classNo}";
    String MEMBER_ROWS = """
            SELECT e.student_no,s.display_name AS student_name,e.final_grade FROM dbo.enrollments e
            JOIN dbo.students s ON s.student_no=e.student_no
            JOIN dbo.teaching_classes tc ON tc.term_code=e.term_code AND tc.course_code=e.course_code AND tc.class_no=e.class_no
            WHERE tc.teacher_no=#{actor} AND
            """ + KEY;
    @Select(NOW + CLASS_ROWS + " ORDER BY t.enrollment_starts_at DESC,tc.course_code,tc.class_no")
    List<GradeRows.TeachingClass> classes(String actor);
    @Select(NOW + CLASS_ROWS + " AND " + KEY)
    GradeRows.TeachingClass teachingClass(@Param("actor") String actor, @Param("key") TeachingClassKey key);
    @Select(MEMBER_ROWS + " ORDER BY e.student_no")
    List<GradeRows.Member> roster(@Param("actor") String actor, @Param("key") TeachingClassKey key);
    @Select(MEMBER_ROWS + " AND e.student_no=#{student}")
    GradeRows.Member member(@Param("actor") String actor, @Param("key") TeachingClassKey key, @Param("student") String student);
    @Select("SELECT term_code FROM dbo.terms WITH(HOLDLOCK) WHERE term_code=#{term}")
    String lockTerm(String term);
    // Recheck time, live instructor, enrollment/class pairing and NULL at the actual write.
    @Update(NOW + "UPDATE e SET final_grade=#{grade} FROM dbo.enrollments e "
            + "JOIN dbo.teaching_classes tc ON tc.term_code=e.term_code AND tc.course_code=e.course_code AND tc.class_no=e.class_no "
            + "JOIN dbo.terms t ON t.term_code=tc.term_code WHERE " + KEY
            + " AND tc.teacher_no=#{actor} AND e.student_no=#{student} AND e.final_grade IS NULL AND " + GRADE_WINDOW)
    int recordOnce(@Param("actor") String actor, @Param("key") TeachingClassKey key, @Param("student") String student, @Param("grade") int grade);
    @Select("""
            SELECT e.term_code,e.course_code,e.class_no,t.title AS term_name,c.title AS course_name,
                   teacher.display_name AS teacher_name,e.final_grade
            FROM dbo.enrollments e JOIN dbo.terms t ON t.term_code=e.term_code JOIN dbo.courses c ON c.course_code=e.course_code
            JOIN dbo.teaching_classes tc ON tc.term_code=e.term_code AND tc.course_code=e.course_code AND tc.class_no=e.class_no
            JOIN dbo.teachers teacher ON teacher.teacher_no=tc.teacher_no
            WHERE e.student_no=#{actor} ORDER BY t.enrollment_starts_at DESC,e.course_code,e.class_no
            """)
    List<GradeRows.MyGrade> mine(String actor);
}
