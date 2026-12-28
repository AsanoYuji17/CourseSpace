package cn.edu.course.admin;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import cn.edu.course.identity.AccountDeletedEvent;
import cn.edu.course.teaching.TeachingClassKey;
import cn.edu.course.teaching.TeachingClassLockMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@PreAuthorize("hasRole('ADMIN')")
public class AdminMaintenanceService {
    private final AdminMapper mapper;
    private final PasswordEncoder passwords;
    private final ApplicationEventPublisher events;
    private final TeachingClassLockMapper classLocks;
    public AdminMaintenanceService(AdminMapper mapper, PasswordEncoder passwords, ApplicationEventPublisher events, TeachingClassLockMapper classLocks) { this.mapper = mapper; this.passwords = passwords; this.events = events; this.classLocks = classLocks; }

    public List<AdminRows.Person> people(String section) { return isTeacher(section) ? mapper.teachers() : mapper.students(); }
    public AdminRows.Person person(String section, String code) { return required(isTeacher(section) ? mapper.teacher(code) : mapper.student(code)); }
    public List<AdminRows.Course> courses() { return mapper.courses(); }
    public AdminRows.Course course(String code) { return required(mapper.course(code)); }
    public List<AdminRows.Term> terms() { return mapper.terms(); }
    public AdminRows.Term term(String code) { return required(mapper.term(code)); }
    public List<AdminRows.TeachingClass> classes() { return mapper.classes(); }
    public AdminRows.TeachingClass teachingClass(String term, String course, String number) { return required(mapper.teachingClass(term, course, number)); }

    @Transactional
    public void createPerson(String section, AdminForms.Person form) {
        boolean teacher = isTeacher(section);
        String code = code(form.code(), 40), name = text(form.name(), "姓名", 50);
        String password = form.password();
        if (password == null || password.isBlank() || password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw invalid("初始密码不能为空，且 UTF-8 编码长度不能超过 72 字节。");
        }
        mapper.insertAccount(code, passwords.encode(password), teacher ? "TEACHER" : "STUDENT");
        if (teacher) mapper.insertTeacher(code, name); else mapper.insertStudent(code, name);
    }

    @Transactional
    public void updatePerson(String section, String code, AdminForms.Person form) {
        immutable(code, form.code());
        String name = text(form.name(), "姓名", 50);
        changed(isTeacher(section) ? mapper.updateTeacher(code, name) : mapper.updateStudent(code, name));
    }

    @Transactional
    public void deletePerson(String section, String code) {
        boolean teacher = isTeacher(section);
        String role = teacher ? "TEACHER" : "STUDENT";
        String username = required(mapper.canonicalUsername(code, role));
        changed(teacher ? mapper.deleteTeacher(code) : mapper.deleteStudent(code));
        changed(mapper.deleteAccount(username, role));
        events.publishEvent(new AccountDeletedEvent(username));
    }

    @Transactional
    public void saveCourse(String existingCode, AdminForms.Course input) {
        var form = new AdminForms.Course(code(input.code(), 20), text(input.name(), "课程名称", 100),
                optional(input.introduction(), "课程简介", 2000), code(input.teacherNo(), 40));
        if (existingCode == null) mapper.insertCourse(form);
        else { immutable(existingCode, form.code()); changed(mapper.updateCourse(form)); }
    }

    @Transactional
    public void deleteCourse(String code) { changed(mapper.deleteCourse(code)); }

    @Transactional
    public void saveTerm(String existingCode, AdminForms.Term form) {
        String code = code(form.code(), 20), name = text(form.name(), "学期名称", 100);
        LocalDateTime start = time(form.startsAt()), end = time(form.endsAt());
        if (!start.isBefore(end)) throw invalid("选退课开始时间必须早于截止时间。");
        if (existingCode == null) mapper.insertTerm(code, name, start, end);
        else { immutable(existingCode, code); changed(mapper.updateTerm(code, name, start, end)); }
    }

    @Transactional
    public void deleteTerm(String code) { changed(mapper.deleteTerm(code)); }

    @Transactional
    public void saveClass(String term, String course, String number, AdminForms.TeachingClass form) {
        String newTerm = code(form.termCode(), 20), newCourse = code(form.courseCode(), 20), newNumber = code(form.classNo(), 10);
        String teacher = code(form.teacherNo(), 40);
        int capacity;
        try { capacity = Integer.parseInt(form.capacity()); }
        catch (NumberFormatException failure) { throw invalid("容量必须是 1 至 2147483647 的整数。"); }
        if (capacity <= 0) throw invalid("容量必须大于 0。");
        if (term == null) mapper.insertClass(newTerm, newCourse, newNumber, teacher, capacity);
        else {
            immutable(term, newTerm); immutable(course, newCourse); immutable(number, newNumber);
            var key = new TeachingClassKey(term, course, number);
            required(classLocks.lock(key));
            int enrolled = classLocks.enrolledCount(key);
            if (capacity < enrolled) throw invalid("容量不能小于当前已选人数（" + enrolled + " 人）。");
            changed(mapper.updateClass(term, course, number, teacher, capacity));
        }
    }

    @Transactional
    public void deleteClass(String term, String course, String number) {
        required(classLocks.lock(new TeachingClassKey(term, course, number)));
        changed(mapper.deleteClass(term, course, number));
    }

    private boolean isTeacher(String section) {
        if (!section.equals("teachers") && !section.equals("students")) throw missing();
        return section.equals("teachers");
    }
    private static String code(String value, int length) {
        String result = text(value, "编号", length);
        if (!result.matches("[A-Za-z0-9_-]+")) throw invalid("编号只能包含英文字母、数字、下划线和短横线。");
        return result;
    }
    private static String text(String value, String label, int max) {
        String result = optional(value, label, max);
        if (result.isBlank()) throw invalid(label + "不能为空。");
        return result;
    }
    private static String optional(String value, String label, int max) {
        String result = value == null ? "" : value.strip();
        if (result.length() > max) throw invalid(label + "不能超过 " + max + " 个字符。");
        return result;
    }
    private static LocalDateTime time(String value) {
        try {
            LocalDateTime parsed = LocalDateTime.parse(value == null ? "" : value);
            if (parsed.getYear() < 1 || parsed.getYear() > 9999 || parsed.getNano() != 0) throw invalid("时间年份需在 1 至 9999，且精确到秒。");
            return parsed;
        } catch (DateTimeParseException failure) { throw invalid("请填写有效的选退课日期和时间。"); }
    }
    private static void immutable(String expected, String submitted) {
        if (!expected.equals(submitted)) throw invalid("已有记录的编号不可修改。");
    }
    private static void changed(int count) { if (count != 1) throw missing(); }
    private static <T> T required(T row) { if (row == null) throw missing(); return row; }
    private static MaintenanceException missing() { return new MaintenanceException(HttpStatus.NOT_FOUND, "记录不存在，可能已被删除。"); }
    private static MaintenanceException invalid(String message) { return new MaintenanceException(HttpStatus.BAD_REQUEST, message); }
}
