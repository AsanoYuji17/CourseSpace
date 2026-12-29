package cn.edu.course.content;

import jakarta.servlet.http.HttpServletResponse;
import cn.edu.course.identity.SignedInUser;
import java.util.Map;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class ContentController {
    private final ContentService service;
    public ContentController(ContentService service) { this.service = service; }

    @ModelAttribute
    public void noCache(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @GetMapping("/teacher/courses")
    public String courses(Model model) { model.addAttribute("courses", service.teacherCourses()); return "content/courses"; }
    @GetMapping("/teacher/courses/{course}/outline")
    public String teacherOutline(@PathVariable String course, Model model) {
        model.addAttribute("course", service.teacherCourse(course)); return outline(course, true, model);
    }
    @GetMapping("/student/courses/{course}/outline")
    public String studentOutline(@PathVariable String course, @RequestParam(required = false) String from, Model model) {
        var row = service.studentCourse(course);
        model.addAttribute("course", row);
        studentNavigation(from, row.canRead(), model);
        return outline(course, false, model);
    }
    private void studentNavigation(String from, boolean canRead, Model model) {
        String source = "classes".equals(from) || "enrollments".equals(from)
                ? from : canRead ? "enrollments" : "classes";
        model.addAttribute("courseSource", source);
        model.addAttribute("courseListPath", "/student/" + source);
        model.addAttribute("courseListLabel", "classes".equals(source) ? "返回选课教学班" : "返回我的课程");
        model.addAttribute("activeNav", source);
    }
    private String outline(String course, boolean teacher, Model model) {
        model.addAttribute("teacher", teacher); model.addAttribute("chapters", service.outline(course)); return "content/outline";
    }
    @GetMapping("/student/courses/{course}/chapters/{id}")
    public String studentChapter(@PathVariable String course, @PathVariable long id, @RequestParam(required = false) String from, Model model) {
        model.addAttribute("chapter", service.studentChapter(course, id));
        var row = service.studentCourse(course);
        model.addAttribute("course", row);
        studentNavigation(from, row.canRead(), model);
        model.addAttribute("teacher", false); return "content/chapter";
    }
    @GetMapping("/teacher/courses/{course}/chapters/{id}")
    public String teacherChapter(@PathVariable String course, @PathVariable long id, Model model) {
        model.addAttribute("chapter", service.teacherChapter(course, id));
        model.addAttribute("course", service.teacherCourse(course)); model.addAttribute("teacher", true); return "content/chapter";
    }
    @GetMapping("/teacher/courses/{course}/chapters/new")
    public String newChapter(@PathVariable String course, Model model) {
        return form(course, null, new ContentRows.Form("", "", "", ""), model);
    }
    @GetMapping("/teacher/courses/{course}/chapters/{id}/edit")
    public String edit(@PathVariable String course, @PathVariable long id, Model model) {
        service.editableCourse(course);
        var row = service.teacherChapter(course, id);
        return form(course, id, new ContentRows.Form(String.valueOf(row.position()), row.title(), row.body(), row.externalUrl()), model);
    }
    @PostMapping("/teacher/courses/{course}/chapters")
    public String create(@PathVariable String course, @ModelAttribute("form") ContentRows.Form input, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(course, null, input, model, response, flash);
    }
    @PostMapping("/teacher/courses/{course}/chapters/{id}")
    public String update(@PathVariable String course, @PathVariable long id, @ModelAttribute("form") ContentRows.Form input, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(course, id, input, model, response, flash);
    }
    private String save(String course, Long id, ContentRows.Form input, Model model, HttpServletResponse response, RedirectAttributes flash) {
        try { service.save(course, id, input); }
        catch (ContentException failure) {
            if (failure.status() != HttpStatus.BAD_REQUEST) throw failure;
            response.setStatus(400); model.addAttribute("error", failure.getMessage()); return form(course, id, input, model);
        } catch (DataIntegrityViolationException failure) {
            response.setStatus(409); model.addAttribute("error", "该课程的章节序号已被使用，或记录已变化，请检查后重试。"); return form(course, id, input, model);
        }
        flash.addFlashAttribute("message", id == null ? "章节已发布。" : "章节已保存。"); return redirect(course);
    }
    private String form(String course, Long id, ContentRows.Form input, Model model) {
        model.addAttribute("course", service.editableCourse(course)); model.addAttribute("id", id); model.addAttribute("form", input);
        return "content/form";
    }
    @GetMapping("/teacher/courses/{course}/chapters/{id}/delete")
    public String confirmDelete(@PathVariable String course, @PathVariable long id, Model model) {
        model.addAttribute("course", service.editableCourse(course)); model.addAttribute("chapter", service.teacherChapter(course, id)); return "content/delete";
    }
    @PostMapping("/teacher/courses/{course}/chapters/{id}/delete")
    public String delete(@PathVariable String course, @PathVariable long id, RedirectAttributes flash) {
        service.delete(course, id); flash.addFlashAttribute("message", "章节已删除。"); return redirect(course);
    }
    private String redirect(String course) { return "redirect:/teacher/courses/" + course + "/outline"; }
    @ExceptionHandler(ContentException.class)
    public ModelAndView rejected(ContentException failure, @AuthenticationPrincipal SignedInUser user) {
        return new ModelAndView("content/result", Map.of("message", failure.getMessage()), failure.status())
                .addObject("currentUser", user);
    }
}
