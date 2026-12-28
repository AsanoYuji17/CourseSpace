package cn.edu.course.admin;

import jakarta.servlet.http.HttpServletResponse;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin")
public class AdminMaintenanceController {
    private final AdminMaintenanceService service;
    public AdminMaintenanceController(AdminMaintenanceService service) { this.service = service; }

    @GetMapping("/{section:teachers|students|courses|terms|classes}")
    public String list(@PathVariable String section, Model model) {
        base(section, model);
        List<String> headers;
        List<AdminRows.TableRow> rows;
        String base = basePath(section);
        switch (section) {
            case "teachers", "students" -> {
                headers = List.of(section.equals("teachers") ? "工号" : "学号", "姓名");
                rows = service.people(section).stream().map(row -> tableRow(List.of(row.code(), row.name()), base + "/" + row.code())).toList();
            }
            case "courses" -> {
                headers = List.of("课程代码", "名称", "简介", "负责人");
                rows = service.courses().stream().map(row -> tableRow(List.of(row.code(), row.name(), row.introduction(), row.teacherName() + "（" + row.teacherNo() + "）"), base + "/" + row.code())).toList();
            }
            case "terms" -> {
                headers = List.of("学期代码", "名称", "选退课开始", "选退课截止");
                rows = service.terms().stream().map(row -> tableRow(List.of(row.code(), row.name(), row.startsAt().toString().replace('T', ' '), row.endsAt().toString().replace('T', ' ')), base + "/" + row.code())).toList();
            }
            default -> {
                headers = List.of("学期", "课程", "班号", "授课教师", "容量", "已选", "剩余");
                rows = service.classes().stream().map(row -> tableRow(List.of(row.termName() + "（" + row.termCode() + "）", row.courseName() + "（" + row.courseCode() + "）", row.classNo(), row.teacherName() + "（" + row.teacherNo() + "）", String.valueOf(row.capacity()), String.valueOf(row.enrolledCount()), String.valueOf(row.capacity() - row.enrolledCount())), classPath(row.termCode(), row.courseCode(), row.classNo()))).toList();
            }
        }
        model.addAttribute("headers", headers); model.addAttribute("rows", rows);
        return "admin/list";
    }

    @GetMapping("/{section:teachers|students|courses|terms|classes}/new")
    public String newForm(@PathVariable String section, Model model) {
        return switch (section) {
            case "teachers", "students" -> personForm(section, new AdminForms.Person("", "", ""), false, model);
            case "courses" -> courseForm(new AdminForms.Course("", "", "", ""), false, model);
            case "terms" -> termForm(new AdminForms.Term("", "", "", ""), false, model);
            default -> classForm(new AdminForms.TeachingClass("", "", "", "", ""), false, model);
        };
    }

    @GetMapping("/{section:teachers|students|courses|terms}/{code}/edit")
    public String edit(@PathVariable String section, @PathVariable String code, Model model) {
        return switch (section) {
            case "teachers", "students" -> {
                var row = service.person(section, code);
                yield personForm(section, new AdminForms.Person(row.code(), row.name(), ""), true, model);
            }
            case "courses" -> {
                var row = service.course(code);
                yield courseForm(new AdminForms.Course(row.code(), row.name(), row.introduction(), row.teacherNo()), true, model);
            }
            default -> {
                var row = service.term(code);
                yield termForm(new AdminForms.Term(row.code(), row.name(), row.startsAt().toString(), row.endsAt().toString()), true, model);
            }
        };
    }

    @PostMapping("/{section:teachers|students}")
    public String createPerson(@PathVariable String section, @ModelAttribute("form") AdminForms.Person form,
                               Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.createPerson(section, form), () -> personForm(section, form.withoutPassword(), false, model), section, model, response, flash, false);
    }
    @PostMapping("/{section:teachers|students}/{code}")
    public String updatePerson(@PathVariable String section, @PathVariable String code, @ModelAttribute("form") AdminForms.Person form,
                               Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.updatePerson(section, code, form), () -> personForm(section, new AdminForms.Person(code, form.name(), ""), true, model), section, model, response, flash, false);
    }
    @PostMapping("/courses")
    public String createCourse(@ModelAttribute("form") AdminForms.Course form, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.saveCourse(null, form), () -> courseForm(form, false, model), "courses", model, response, flash, false);
    }
    @PostMapping("/courses/{code}")
    public String updateCourse(@PathVariable String code, @ModelAttribute("form") AdminForms.Course form, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.saveCourse(code, form), () -> courseForm(new AdminForms.Course(code, form.name(), form.introduction(), form.teacherNo()), true, model), "courses", model, response, flash, false);
    }
    @PostMapping("/terms")
    public String createTerm(@ModelAttribute("form") AdminForms.Term form, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.saveTerm(null, form), () -> termForm(form, false, model), "terms", model, response, flash, false);
    }
    @PostMapping("/terms/{code}")
    public String updateTerm(@PathVariable String code, @ModelAttribute("form") AdminForms.Term form, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.saveTerm(code, form), () -> termForm(new AdminForms.Term(code, form.name(), form.startsAt(), form.endsAt()), true, model), "terms", model, response, flash, false);
    }
    @PostMapping("/classes")
    public String createClass(@ModelAttribute("form") AdminForms.TeachingClass form, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.saveClass(null, null, null, form), () -> classForm(form, false, model), "classes", model, response, flash, false);
    }

    @GetMapping("/classes/{term}/{course}/{number}/edit")
    public String editClass(@PathVariable String term, @PathVariable String course, @PathVariable String number, Model model) {
        var row = service.teachingClass(term, course, number);
        return classForm(new AdminForms.TeachingClass(term, course, number, row.teacherNo(), String.valueOf(row.capacity())), true, model);
    }
    @PostMapping("/classes/{term}/{course}/{number}")
    public String updateClass(@PathVariable String term, @PathVariable String course, @PathVariable String number,
                             @ModelAttribute("form") AdminForms.TeachingClass form, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.saveClass(term, course, number, form), () -> classForm(new AdminForms.TeachingClass(term, course, number, form.teacherNo(), form.capacity()), true, model), "classes", model, response, flash, false);
    }

    @GetMapping("/{section:teachers|students|courses|terms}/{code}/delete")
    public String deletePage(@PathVariable String section, @PathVariable String code, Model model) {
        String name = switch (section) {
            case "teachers", "students" -> service.person(section, code).name();
            case "courses" -> service.course(code).name();
            default -> service.term(code).name();
        };
        return deleteForm(section, code + " · " + name, basePath(section) + "/" + code + "/delete", model);
    }
    @PostMapping("/{section:teachers|students|courses|terms}/{code}/delete")
    public String delete(@PathVariable String section, @PathVariable String code, Model model, HttpServletResponse response, RedirectAttributes flash) {
        Runnable action = switch (section) {
            case "teachers", "students" -> () -> service.deletePerson(section, code);
            case "courses" -> () -> service.deleteCourse(code);
            default -> () -> service.deleteTerm(code);
        };
        return save(action, () -> deletePage(section, code, model), section, model, response, flash, true);
    }
    @GetMapping("/classes/{term}/{course}/{number}/delete")
    public String deleteClassPage(@PathVariable String term, @PathVariable String course, @PathVariable String number, Model model) {
        service.teachingClass(term, course, number);
        return deleteForm("classes", term + " / " + course + " / " + number, classPath(term, course, number) + "/delete", model);
    }
    @PostMapping("/classes/{term}/{course}/{number}/delete")
    public String deleteClass(@PathVariable String term, @PathVariable String course, @PathVariable String number, Model model, HttpServletResponse response, RedirectAttributes flash) {
        return save(() -> service.deleteClass(term, course, number), () -> deleteClassPage(term, course, number, model), "classes", model, response, flash, true);
    }

    @ExceptionHandler(MaintenanceException.class)
    public ModelAndView missing(MaintenanceException failure) {
        return new ModelAndView("admin/error", java.util.Map.of("message", failure.getMessage()), failure.status());
    }

    private String save(Runnable action, Supplier<String> redisplay, String section, Model model, HttpServletResponse response, RedirectAttributes flash, boolean deleting) {
        try {
            action.run();
            flash.addFlashAttribute("message", deleting ? "已删除。" : "已保存。");
            return "redirect:" + basePath(section);
        } catch (MaintenanceException failure) {
            response.setStatus(failure.status().value()); model.addAttribute("error", failure.getMessage());
        } catch (DataIntegrityViolationException failure) {
            response.setStatus(HttpStatus.CONFLICT.value());
            Throwable cause = failure.getMostSpecificCause();
            boolean duplicate = cause instanceof SQLException sql && (sql.getErrorCode() == 2627 || sql.getErrorCode() == 2601);
            model.addAttribute("error", duplicate ? "编号已存在，请使用其他编号。" : deleting ? "该记录仍被引用，无法删除。" : "所选关联记录已不存在或不符合约束，请核对后重试。");
        }
        return redisplay.get();
    }

    private String personForm(String section, AdminForms.Person form, boolean editing, Model model) {
        formBase(section, form, editing, basePath(section) + (editing ? "/" + form.code() : ""), model);
        return "admin/person-form";
    }
    private String courseForm(AdminForms.Course form, boolean editing, Model model) {
        formBase("courses", form, editing, "/admin/courses" + (editing ? "/" + form.code() : ""), model);
        model.addAttribute("teachers", service.people("teachers")); return "admin/course-form";
    }
    private String termForm(AdminForms.Term form, boolean editing, Model model) {
        formBase("terms", form, editing, "/admin/terms" + (editing ? "/" + form.code() : ""), model);
        return "admin/term-form";
    }
    private String classForm(AdminForms.TeachingClass form, boolean editing, Model model) {
        formBase("classes", form, editing, editing ? classPath(form.termCode(), form.courseCode(), form.classNo()) : "/admin/classes", model);
        model.addAttribute("teachers", service.people("teachers")); model.addAttribute("courses", service.courses()); model.addAttribute("terms", service.terms());
        return "admin/class-form";
    }
    private String deleteForm(String section, String description, String action, Model model) {
        base(section, model); model.addAttribute("description", description); model.addAttribute("action", action);
        return "admin/delete";
    }
    private void formBase(String section, Object form, boolean editing, String action, Model model) {
        base(section, model); model.addAttribute("form", form); model.addAttribute("editing", editing); model.addAttribute("action", action);
    }
    private void base(String section, Model model) {
        model.addAttribute("section", section); model.addAttribute("basePath", basePath(section));
        model.addAttribute("pageTitle", switch (section) { case "teachers" -> "教师管理"; case "students" -> "学生管理"; case "courses" -> "课程管理"; case "terms" -> "学期管理"; default -> "教学班管理"; });
    }
    private static String basePath(String section) { return "/admin/" + section; }
    private static String classPath(String term, String course, String number) { return "/admin/classes/" + term + "/" + course + "/" + number; }
    private static AdminRows.TableRow tableRow(List<String> cells, String path) { return new AdminRows.TableRow(cells, path + "/edit", path + "/delete"); }
}
