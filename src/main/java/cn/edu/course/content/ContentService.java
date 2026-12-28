package cn.edu.course.content;

import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ContentService {
    private final ContentMapper mapper;
    public ContentService(ContentMapper mapper) { this.mapper = mapper; }

    @PreAuthorize("hasRole('TEACHER')")
    public List<ContentRows.Course> teacherCourses() { return mapper.teacherCourses(actor()); }
    @PreAuthorize("hasRole('TEACHER')")
    public ContentRows.Course teacherCourse(String course) { code(course); return allowed(mapper.teacherCourse(actor(), course)); }
    @PreAuthorize("hasRole('STUDENT')")
    public ContentRows.Course studentCourse(String course) {
        code(course);
        var row = mapper.studentCourse(actor(), course);
        if (row == null) throw missing();
        return row;
    }
    @PreAuthorize("hasAnyRole('TEACHER','STUDENT')")
    public List<ContentRows.ChapterTitle> outline(String course) { code(course); return mapper.outline(course); }
    @PreAuthorize("hasRole('STUDENT')")
    public ContentRows.Chapter studentChapter(String course, long id) { code(course); return allowed(mapper.studentChapter(actor(), course, id)); }
    @PreAuthorize("hasRole('TEACHER')")
    public ContentRows.Chapter teacherChapter(String course, long id) { code(course); return allowed(mapper.teacherChapter(actor(), course, id)); }
    @PreAuthorize("hasRole('TEACHER')")
    public ContentRows.Course editableCourse(String course) {
        var row = teacherCourse(course);
        if (!row.canEdit()) throw denied();
        return row;
    }

    @Transactional
    @PreAuthorize("hasRole('TEACHER')")
    public void save(String course, Long id, ContentRows.Form form) {
        code(course);
        String actual = allowed(mapper.lockOwnedCourse(actor(), course));
        int position;
        try { position = Integer.parseInt(form.position()); }
        catch (NumberFormatException failure) { throw invalid("章节序号必须是 1 至 2147483647 的整数。"); }
        if (position < 1) throw invalid("章节序号必须大于 0。");
        String title = form.title() == null ? "" : form.title().strip();
        if (title.isBlank() || title.length() > 200) throw invalid("章节标题不能为空，且不能超过 200 个字符。");
        String url = form.externalUrl() == null ? "" : form.externalUrl().strip();
        if (!url.isEmpty() && ContentLinks.safe(url) == null) throw invalid("资料链接须为有效的 http 或 https 地址，最长 2000 个字符，不含账号信息。");
        String body = form.body() == null ? "" : form.body();
        int count = id == null ? mapper.insert(actual, position, title, body, url.isEmpty() ? null : url)
                : mapper.update(actual, id, position, title, body, url.isEmpty() ? null : url);
        if (count != 1) throw missing();
    }
    @Transactional
    @PreAuthorize("hasRole('TEACHER')")
    public void delete(String course, long id) {
        code(course);
        String actual = allowed(mapper.lockOwnedCourse(actor(), course));
        if (mapper.delete(actual, id) != 1) throw missing();
    }

    private static String actor() { return SecurityContextHolder.getContext().getAuthentication().getName(); }
    private static void code(String value) {
        if (value == null || value.length() > 20 || !value.matches("[A-Za-z0-9_-]+")) throw invalid("课程代码格式不正确。");
    }
    private static <T> T allowed(T row) { if (row == null) throw denied(); return row; }
    private static ContentException denied() { return new ContentException(HttpStatus.FORBIDDEN, "没有该内容的访问或维护权限，请返回课程页面确认当前身份与选课关系。"); }
    private static ContentException missing() { return new ContentException(HttpStatus.NOT_FOUND, "课程或章节不存在，可能已被删除。"); }
    private static ContentException invalid(String message) { return new ContentException(HttpStatus.BAD_REQUEST, message); }
}
