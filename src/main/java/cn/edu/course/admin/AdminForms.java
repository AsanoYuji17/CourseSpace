package cn.edu.course.admin;

/** Form values stay strings until service validation, so invalid input can be redisplayed safely. */
public final class AdminForms {
    private AdminForms() { }
    public record Person(String code, String name, String password) {
        public Person withoutPassword() { return new Person(code, name, ""); }
        @Override public String toString() { return "Person[password redacted]"; }
    }
    public record Course(String code, String name, String introduction, String teacherNo) { }
    public record Term(String code, String name, String startsAt, String endsAt) { }
    public record TeachingClass(String termCode, String courseCode, String classNo, String teacherNo, String capacity) { }
}
