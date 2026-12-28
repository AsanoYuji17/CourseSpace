package cn.edu.course.content;

import java.util.List;
import org.apache.ibatis.annotations.*;

@Mapper
public interface ContentMapper {
    String STUDENT_ACCESS = "EXISTS(SELECT 1 FROM dbo.enrollments e WHERE e.course_code=c.course_code AND e.student_no=#{actor})";
    String TEACHER_ACCESS = "(c.responsible_teacher_no=#{actor} OR EXISTS(SELECT 1 FROM dbo.teaching_classes tc WHERE tc.course_code=c.course_code AND tc.teacher_no=#{actor}))";
    String COURSE = "SELECT c.course_code,c.title,c.introduction,";
    String TEACHER_COURSE = COURSE + "CAST(1 AS bit) AS can_read,CAST(CASE WHEN c.responsible_teacher_no=#{actor} THEN 1 ELSE 0 END AS bit) AS can_edit FROM dbo.courses c WHERE " + TEACHER_ACCESS;
    String CHAPTER = "SELECT ch.chapter_id,ch.course_code,ch.position,ch.title,ch.body,ch.external_url FROM dbo.chapters ch JOIN dbo.courses c ON c.course_code=ch.course_code WHERE ch.chapter_id=#{id} AND c.course_code=#{course} AND ";

    @Select(TEACHER_COURSE + " ORDER BY c.course_code")
    List<ContentRows.Course> teacherCourses(String actor);
    @Select(TEACHER_COURSE + " AND c.course_code=#{course}")
    ContentRows.Course teacherCourse(@Param("actor") String actor, @Param("course") String course);
    @Select(COURSE + "CAST(CASE WHEN " + STUDENT_ACCESS + " THEN 1 ELSE 0 END AS bit) AS can_read,CAST(0 AS bit) AS can_edit FROM dbo.courses c WHERE c.course_code=#{course}")
    ContentRows.Course studentCourse(@Param("actor") String actor, @Param("course") String course);
    // The outline projection never reads bodies or links, even for enrolled students.
    @Select("SELECT chapter_id,position,title FROM dbo.chapters WHERE course_code=#{course} ORDER BY position")
    List<ContentRows.ChapterTitle> outline(String course);
    // Authorization and body retrieval are one SQL statement, without a cached enrollment decision.
    @Select(CHAPTER + STUDENT_ACCESS)
    ContentRows.Chapter studentChapter(@Param("actor") String actor, @Param("course") String course, @Param("id") long id);
    @Select(CHAPTER + TEACHER_ACCESS)
    ContentRows.Chapter teacherChapter(@Param("actor") String actor, @Param("course") String course, @Param("id") long id);

    // A shared lock survives until commit; an administrator's owner change cannot race this write.
    @Select("SELECT course_code FROM dbo.courses WITH(HOLDLOCK) WHERE course_code=#{course} AND responsible_teacher_no=#{actor}")
    String lockOwnedCourse(@Param("actor") String actor, @Param("course") String course);
    @Insert("INSERT dbo.chapters(course_code,position,title,body,external_url) VALUES(#{course},#{position},#{title},#{body},#{url})")
    int insert(@Param("course") String course, @Param("position") int position, @Param("title") String title, @Param("body") String body, @Param("url") String url);
    @Update("UPDATE dbo.chapters SET position=#{position},title=#{title},body=#{body},external_url=#{url} WHERE course_code=#{course} AND chapter_id=#{id}")
    int update(@Param("course") String course, @Param("id") long id, @Param("position") int position, @Param("title") String title, @Param("body") String body, @Param("url") String url);
    @Delete("DELETE dbo.chapters WHERE course_code=#{course} AND chapter_id=#{id}")
    int delete(@Param("course") String course, @Param("id") long id);
}
