package cn.edu.course.grading;

import cn.edu.course.teaching.TeachingClassKey;
import cn.edu.course.teaching.TeachingClassLockMapper;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GradeService {
    private final GradeMapper mapper;
    private final TeachingClassLockMapper locks;
    public GradeService(GradeMapper mapper, TeachingClassLockMapper locks) { this.mapper = mapper; this.locks = locks; }
    @PreAuthorize("hasRole('TEACHER')")
    public List<GradeRows.TeachingClass> classes() { return mapper.classes(actor()); }
    @PreAuthorize("hasRole('TEACHER')")
    public GradeRows.TeachingClass teachingClass(TeachingClassKey key) {
        validateKey(key);
        var row = mapper.teachingClass(actor(), key);
        if (row == null) throw denied();
        return row;
    }
    @PreAuthorize("hasRole('TEACHER')")
    public List<GradeRows.Member> roster(TeachingClassKey key) { validateKey(key); return mapper.roster(actor(), key); }
    @PreAuthorize("hasRole('TEACHER')")
    public GradeRows.Entry entry(TeachingClassKey key, String student) {
        identifier(student, 40);
        var row = teachingClass(key);
        if (!row.canGrade()) throw conflict("选退课尚未截止，暂不能录入成绩。");
        var member = mapper.member(actor(), row.key(), student);
        if (member == null) throw missing();
        if (member.finalGrade() != null) throw conflict("该学生已录入最终成绩，不能重复录入或覆盖。");
        return new GradeRows.Entry(row, member);
    }
    @PreAuthorize("hasRole('TEACHER')")
    public int validateGrade(String input) {
        String value = input == null ? "" : input.strip();
        if (!value.matches("[0-9]{1,3}")) throw invalidGrade();
        int grade = Integer.parseInt(value);
        if (grade > 100) throw invalidGrade();
        return grade;
    }
    @Transactional
    @PreAuthorize("hasRole('TEACHER')")
    public void record(TeachingClassKey key, String student, String input) {
        validateKey(key); identifier(student, 40);
        if (mapper.lockTerm(key.termCode()) == null) throw missing();
        var locked = locks.lock(key);
        if (locked == null) throw missing();
        // Same term -> class lock order as enrollment. Recheck the instructor after any wait.
        var entry = entry(locked.key(), student);
        int grade = validateGrade(input);
        if (mapper.recordOnce(actor(), entry.teachingClass().key(), entry.member().studentNo(), grade) != 1)
            throw conflict("成绩记录、授课安排或选退课时间已变化，请刷新后重试。");
    }
    @PreAuthorize("hasRole('STUDENT')")
    public List<GradeRows.MyGrade> mine() { return mapper.mine(actor()); }

    private static String actor() { return SecurityContextHolder.getContext().getAuthentication().getName(); }
    private static void validateKey(TeachingClassKey key) { identifier(key.termCode(), 20); identifier(key.courseCode(), 20); identifier(key.classNo(), 10); }
    private static void identifier(String value, int max) {
        if (value == null || value.length() > max || !value.matches("[A-Za-z0-9_-]+")) throw new GradeException(HttpStatus.BAD_REQUEST, "学期、课程、班号或学号格式不正确。");
    }
    private static GradeException invalidGrade() { return new GradeException(HttpStatus.BAD_REQUEST, "最终成绩必须为 0 至 100 的整数，不接受小数、空值或科学计数法。"); }
    private static GradeException denied() { return new GradeException(HttpStatus.FORBIDDEN, "只有该教学班当前授课教师可以查看名单和录入成绩。"); }
    private static GradeException missing() { return new GradeException(HttpStatus.NOT_FOUND, "教学班或该班学生的选课记录不存在，可能已被调整。"); }
    private static GradeException conflict(String message) { return new GradeException(HttpStatus.CONFLICT, message); }
}
