package cn.edu.course.grading;

import java.time.LocalDateTime;
import cn.edu.course.teaching.TeachingClassKey;

public final class GradeRows {
    private GradeRows() { }
    public record TeachingClass(String termCode, String courseCode, String classNo, String termName,
                                String courseName, String teacherName, int capacity, int enrolledCount,
                                LocalDateTime endsAt, boolean canGrade) {
        public int remainingSeats() { return capacity - enrolledCount; }
        public TeachingClassKey key() { return new TeachingClassKey(termCode, courseCode, classNo); }
    }
    public record Member(String studentNo, String studentName, Integer finalGrade) { }
    public record MyGrade(String termCode, String courseCode, String classNo, String termName,
                          String courseName, String teacherName, Integer finalGrade) { }
    public record Entry(TeachingClass teachingClass, Member member) { }
}
