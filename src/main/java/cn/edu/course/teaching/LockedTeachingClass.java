package cn.edu.course.teaching;

public record LockedTeachingClass(String termCode, String courseCode, String classNo, int capacity) {
    public TeachingClassKey key() { return new TeachingClassKey(termCode, courseCode, classNo); }
}
