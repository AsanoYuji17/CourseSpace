package cn.edu.course.catalog;

/** Public catalog projection: deliberately excludes student, grade and chapter detail fields. */
public record CourseClassRow(
        String courseCode,
        String courseTitle,
        String introduction,
        String termCode,
        String termTitle,
        String classNo,
        String teacherName,
        int capacity,
        int enrolledCount,
        int remainingSeats) {
}
