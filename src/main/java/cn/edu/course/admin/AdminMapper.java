package cn.edu.course.admin;

import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface AdminMapper {
    @Select("SELECT teacher_no AS code, display_name AS name FROM dbo.teachers ORDER BY teacher_no")
    List<AdminRows.Person> teachers();
    @Select("SELECT student_no AS code, display_name AS name FROM dbo.students ORDER BY student_no")
    List<AdminRows.Person> students();
    @Select("SELECT teacher_no AS code, display_name AS name FROM dbo.teachers WHERE teacher_no=#{code}")
    AdminRows.Person teacher(String code);
    @Select("SELECT student_no AS code, display_name AS name FROM dbo.students WHERE student_no=#{code}")
    AdminRows.Person student(String code);
    @Insert("INSERT dbo.accounts(username,password_hash,role) VALUES(#{code},#{hash},#{role})")
    int insertAccount(@Param("code") String code, @Param("hash") String hash, @Param("role") String role);
    @Insert("INSERT dbo.teachers(teacher_no,display_name) VALUES(#{code},#{name})")
    int insertTeacher(@Param("code") String code, @Param("name") String name);
    @Insert("INSERT dbo.students(student_no,display_name) VALUES(#{code},#{name})")
    int insertStudent(@Param("code") String code, @Param("name") String name);
    @Update("UPDATE dbo.teachers SET display_name=#{name} WHERE teacher_no=#{code}")
    int updateTeacher(@Param("code") String code, @Param("name") String name);
    @Update("UPDATE dbo.students SET display_name=#{name} WHERE student_no=#{code}")
    int updateStudent(@Param("code") String code, @Param("name") String name);
    @Delete("DELETE dbo.teachers WHERE teacher_no=#{code}") int deleteTeacher(String code);
    @Delete("DELETE dbo.students WHERE student_no=#{code}") int deleteStudent(String code);
    @Delete("DELETE dbo.accounts WHERE username=#{code} AND role=#{role}")
    int deleteAccount(@Param("code") String code, @Param("role") String role);
    @Select("SELECT username FROM dbo.accounts WHERE username=#{code} AND role=#{role}")
    String canonicalUsername(@Param("code") String code, @Param("role") String role);

    String COURSE_SQL = """
            SELECT c.course_code AS code,c.title AS name,c.introduction,c.responsible_teacher_no AS teacher_no,
                   t.display_name AS teacher_name
            FROM dbo.courses c JOIN dbo.teachers t ON t.teacher_no=c.responsible_teacher_no
            """;
    @Select(COURSE_SQL + " ORDER BY c.course_code") List<AdminRows.Course> courses();
    @Select(COURSE_SQL + " WHERE c.course_code=#{code}") AdminRows.Course course(String code);
    @Insert("INSERT dbo.courses(course_code,title,introduction,responsible_teacher_no) VALUES(#{code},#{name},#{introduction},#{teacherNo})")
    int insertCourse(AdminForms.Course form);
    @Update("UPDATE dbo.courses SET title=#{name},introduction=#{introduction},responsible_teacher_no=#{teacherNo} WHERE course_code=#{code}")
    int updateCourse(AdminForms.Course form);
    @Delete("DELETE dbo.courses WHERE course_code=#{code}") int deleteCourse(String code);

    String TERM_SQL = "SELECT term_code AS code,title AS name,enrollment_starts_at AS starts_at,enrollment_ends_at AS ends_at FROM dbo.terms";
    @Select(TERM_SQL + " ORDER BY enrollment_starts_at DESC,term_code") List<AdminRows.Term> terms();
    @Select(TERM_SQL + " WHERE term_code=#{code}") AdminRows.Term term(String code);
    @Insert("INSERT dbo.terms(term_code,title,enrollment_starts_at,enrollment_ends_at) VALUES(#{code},#{name},#{start},#{end})")
    int insertTerm(@Param("code") String code, @Param("name") String name, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
    @Update("UPDATE dbo.terms SET title=#{name},enrollment_starts_at=#{start},enrollment_ends_at=#{end} WHERE term_code=#{code}")
    int updateTerm(@Param("code") String code, @Param("name") String name, @Param("start") LocalDateTime start, @Param("end") LocalDateTime end);
    @Delete("DELETE dbo.terms WHERE term_code=#{code}") int deleteTerm(String code);

    String CLASS_SQL = """
            SELECT tc.term_code,tc.course_code,tc.class_no,tc.teacher_no,tc.capacity,
              (SELECT COUNT(*) FROM dbo.enrollments e WHERE e.term_code=tc.term_code AND e.course_code=tc.course_code AND e.class_no=tc.class_no) AS enrolled_count,
              t.title AS term_name,c.title AS course_name,teacher.display_name AS teacher_name
            FROM dbo.teaching_classes tc JOIN dbo.terms t ON t.term_code=tc.term_code
              JOIN dbo.courses c ON c.course_code=tc.course_code JOIN dbo.teachers teacher ON teacher.teacher_no=tc.teacher_no
            """;
    @Select(CLASS_SQL + " ORDER BY t.enrollment_starts_at DESC,tc.course_code,tc.class_no") List<AdminRows.TeachingClass> classes();
    @Select(CLASS_SQL + " WHERE tc.term_code=#{term} AND tc.course_code=#{course} AND tc.class_no=#{number}")
    AdminRows.TeachingClass teachingClass(@Param("term") String term, @Param("course") String course, @Param("number") String number);
    @Insert("INSERT dbo.teaching_classes(term_code,course_code,class_no,teacher_no,capacity) VALUES(#{termCode},#{courseCode},#{classNo},#{teacherNo},#{capacity})")
    int insertClass(@Param("termCode") String term, @Param("courseCode") String course, @Param("classNo") String number, @Param("teacherNo") String teacher, @Param("capacity") int capacity);
    @Select("SELECT capacity FROM dbo.teaching_classes WITH (UPDLOCK,HOLDLOCK) WHERE term_code=#{term} AND course_code=#{course} AND class_no=#{number}")
    Integer lockClass(@Param("term") String term, @Param("course") String course, @Param("number") String number);
    @Select("SELECT COUNT(*) FROM dbo.enrollments WHERE term_code=#{term} AND course_code=#{course} AND class_no=#{number}")
    int enrolledCount(@Param("term") String term, @Param("course") String course, @Param("number") String number);
    @Update("UPDATE dbo.teaching_classes SET teacher_no=#{teacherNo},capacity=#{capacity} WHERE term_code=#{termCode} AND course_code=#{courseCode} AND class_no=#{classNo}")
    int updateClass(@Param("termCode") String term, @Param("courseCode") String course, @Param("classNo") String number, @Param("teacherNo") String teacher, @Param("capacity") int capacity);
    @Delete("DELETE dbo.teaching_classes WHERE term_code=#{term} AND course_code=#{course} AND class_no=#{number}")
    int deleteClass(@Param("term") String term, @Param("course") String course, @Param("number") String number);
}
