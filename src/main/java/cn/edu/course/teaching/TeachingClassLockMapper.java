package cn.edu.course.teaching;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Select;

/** All enrollment-count writers lock this row before reading the count or changing a class. */
@Mapper
public interface TeachingClassLockMapper {
    @Select("SELECT term_code,course_code,class_no,capacity FROM dbo.teaching_classes WITH (UPDLOCK,HOLDLOCK) WHERE term_code=#{termCode} AND course_code=#{courseCode} AND class_no=#{classNo}")
    LockedTeachingClass lock(TeachingClassKey key);
    @Select("SELECT COUNT(*) FROM dbo.enrollments WHERE term_code=#{termCode} AND course_code=#{courseCode} AND class_no=#{classNo}")
    int enrolledCount(TeachingClassKey key);
}
