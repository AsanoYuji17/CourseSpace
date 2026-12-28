package cn.edu.course.enrollment;

import java.time.LocalDateTime;

public final class EnrollmentRows {
    private EnrollmentRows() { }
    public record ClassRow(String termCode, String courseCode, String classNo, String termName, String courseName,
                           String introduction, String teacherName, int capacity, int enrolledCount,
                           LocalDateTime startsAt, LocalDateTime endsAt, boolean windowOpen,
                           String selectedClassNo, boolean selectedHere, boolean hasGrade) {
        public int remainingSeats() { return capacity - enrolledCount; }
        public boolean canEnroll() { return windowOpen && selectedClassNo == null && remainingSeats() > 0; }
        public boolean canDrop() { return windowOpen && selectedHere && !hasGrade; }
    }
    public record Existing(String classNo, boolean hasGrade) { }
    public record CourseOutline(String courseCode, String title, String introduction) { }
    public record ChapterTitle(int position, String title) { }
}
