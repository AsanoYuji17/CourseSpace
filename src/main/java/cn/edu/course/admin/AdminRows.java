package cn.edu.course.admin;

import java.time.LocalDateTime;
import java.util.List;

public final class AdminRows {
    private AdminRows() { }
    public record Person(String code, String name) { }
    public record Course(String code, String name, String introduction, String teacherNo, String teacherName) { }
    public record Term(String code, String name, LocalDateTime startsAt, LocalDateTime endsAt) { }
    public record TeachingClass(String termCode, String courseCode, String classNo, String teacherNo,
                                int capacity, int enrolledCount, String termName, String courseName, String teacherName) { }
    public record TableRow(List<String> cells, String editUrl, String deleteUrl) { }
}
