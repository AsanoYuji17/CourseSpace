package cn.edu.course.enrollment;

import cn.edu.course.teaching.TeachingClassKey;
import cn.edu.course.teaching.TeachingClassLockMapper;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@PreAuthorize("hasRole('STUDENT')")
public class StudentEnrollmentService {
    private final StudentEnrollmentMapper mapper;
    private final TeachingClassLockMapper classLocks;
    public StudentEnrollmentService(StudentEnrollmentMapper mapper, TeachingClassLockMapper classLocks) { this.mapper = mapper; this.classLocks = classLocks; }

    public List<EnrollmentRows.ClassRow> available() { return mapper.available(student()); }
    public List<EnrollmentRows.ClassRow> mine() { return mapper.mine(student()); }
    public EnrollmentRows.ClassRow ownClass(String term, String course, String number) {
        key(term, course, number);
        return required(mapper.ownClass(student(), term, course, number));
    }
    public EnrollmentRows.CourseOutline course(String course) { identifier(course, 20); return required(mapper.course(course)); }
    public List<EnrollmentRows.ChapterTitle> outline(String course) { return mapper.outline(course); }

    @Transactional
    public void enroll(String term, String course, String number) {
        var requested = key(term, course, number);
        required(mapper.lockTerm(requested.termCode()));
        var locked = required(classLocks.lock(requested));
        var actual = locked.key();
        String student = liveStudent();
        requireWindow(actual.termCode());
        if (mapper.existing(student, actual.termCode(), actual.courseCode()) != null) throw conflict("该学期已选这门课程，请先退课后再改选教学班。");
        if (classLocks.enrolledCount(actual) >= locked.capacity()) throw conflict("该教学班已满，请选择其他教学班。");
        if (mapper.enrollWhenOpen(student, actual.termCode(), actual.courseCode(), actual.classNo()) != 1) throw closed();
    }

    @Transactional
    public void drop(String term, String course, String number) {
        var requested = key(term, course, number);
        required(mapper.lockTerm(requested.termCode()));
        var actual = required(classLocks.lock(requested)).key();
        String student = liveStudent();
        requireWindow(actual.termCode());
        var own = mapper.ownClass(student, actual.termCode(), actual.courseCode(), actual.classNo());
        if (own == null) throw new EnrollmentException(HttpStatus.NOT_FOUND, "没有找到你在该教学班的选课记录。");
        if (own.hasGrade()) throw conflict("已录入成绩的选课记录不能退课。");
        if (mapper.dropWhenOpen(student, actual.termCode(), actual.courseCode(), actual.classNo()) != 1) throw conflict("选退课时间已结束或记录已变化，请刷新后重试。");
    }

    private String liveStudent() {
        String name = mapper.lockStudent(student());
        if (name == null) throw new EnrollmentException(HttpStatus.FORBIDDEN, "学生身份已不可用，请重新登录。");
        return name;
    }
    private void requireWindow(String term) { if (!Integer.valueOf(1).equals(mapper.windowOpen(term))) throw closed(); }
    private static String student() { return SecurityContextHolder.getContext().getAuthentication().getName(); }
    private static TeachingClassKey key(String term, String course, String number) {
        identifier(term, 20); identifier(course, 20); identifier(number, 10);
        return new TeachingClassKey(term, course, number);
    }
    private static void identifier(String value, int limit) {
        if (value == null || value.length() > limit || !value.matches("[A-Za-z0-9_-]+")) throw new EnrollmentException(HttpStatus.BAD_REQUEST, "课程、学期或班号格式不正确。");
    }
    private static <T> T required(T row) {
        if (row == null) throw new EnrollmentException(HttpStatus.NOT_FOUND, "课程、学期或教学班不存在，可能已被调整。");
        return row;
    }
    private static EnrollmentException conflict(String message) { return new EnrollmentException(HttpStatus.CONFLICT, message); }
    private static EnrollmentException closed() { return conflict("当前不在该学期的选退课时间内。"); }
}
