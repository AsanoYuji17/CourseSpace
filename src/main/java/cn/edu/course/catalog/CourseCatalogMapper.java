package cn.edu.course.catalog;

import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface CourseCatalogMapper {
    @Select("""
            SELECT c.course_code, c.title AS course_title, c.introduction,
                   t.term_code, t.title AS term_title, tc.class_no,
                   teacher.display_name AS teacher_name, tc.capacity,
                   COALESCE(e.enrolled_count, 0) AS enrolled_count,
                   tc.capacity - COALESCE(e.enrolled_count, 0) AS remaining_seats
            FROM dbo.teaching_classes tc
            JOIN dbo.courses c ON c.course_code = tc.course_code
            JOIN dbo.terms t ON t.term_code = tc.term_code
            JOIN dbo.teachers teacher ON teacher.teacher_no = tc.teacher_no
            LEFT JOIN (
                SELECT term_code, course_code, class_no, COUNT(*) AS enrolled_count
                FROM dbo.enrollments
                GROUP BY term_code, course_code, class_no
            ) e ON e.term_code = tc.term_code AND e.course_code = tc.course_code AND e.class_no = tc.class_no
            ORDER BY t.enrollment_starts_at DESC, c.course_code, tc.class_no
            """)
    List<CourseClassRow> findAllClasses();
}
