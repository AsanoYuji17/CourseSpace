package cn.edu.course.identity;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface AccountMapper {
    @Select("""
            SELECT a.username, a.password_hash, a.role, a.is_enabled AS enabled,
                   CASE a.role WHEN 'ADMIN' THEN N'管理员'
                               WHEN 'TEACHER' THEN t.display_name
                               WHEN 'STUDENT' THEN s.display_name END AS display_name
            FROM dbo.accounts a
            LEFT JOIN dbo.teachers t ON t.teacher_no = a.username AND a.role = 'TEACHER'
            LEFT JOIN dbo.students s ON s.student_no = a.username AND a.role = 'STUDENT'
            WHERE a.username = #{username}
            """)
    AccountLoginRow findForLogin(@Param("username") String username);
}
