package cn.edu.course.enrollment;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/student")
public class StudentEnrollmentController {
    private final StudentEnrollmentService service;
    public StudentEnrollmentController(StudentEnrollmentService service) { this.service = service; }

    @GetMapping("/classes")
    public String classes(Model model) { model.addAttribute("rows", service.available()); model.addAttribute("mine", false); return "student/classes"; }
    @GetMapping("/enrollments")
    public String mine(Model model) { model.addAttribute("rows", service.mine()); model.addAttribute("mine", true); return "student/classes"; }
    @GetMapping("/courses/{course}/outline")
    public String outline(@PathVariable String course, Model model) {
        model.addAttribute("course", service.course(course)); model.addAttribute("chapters", service.outline(course));
        return "student/outline";
    }
    @PostMapping("/classes/{term}/{course}/{number}/enroll")
    public String enroll(@PathVariable String term, @PathVariable String course, @PathVariable String number, RedirectAttributes flash) {
        service.enroll(term, course, number); flash.addFlashAttribute("message", "选课成功。"); return "redirect:/student/enrollments";
    }
    @GetMapping("/enrollments/{term}/{course}/{number}/drop")
    public String confirmDrop(@PathVariable String term, @PathVariable String course, @PathVariable String number, Model model) {
        model.addAttribute("row", service.ownClass(term, course, number)); return "student/drop";
    }
    @PostMapping("/enrollments/{term}/{course}/{number}/drop")
    public String drop(@PathVariable String term, @PathVariable String course, @PathVariable String number, RedirectAttributes flash) {
        service.drop(term, course, number); flash.addFlashAttribute("message", "退课成功。"); return "redirect:/student/enrollments";
    }
    @ExceptionHandler(EnrollmentException.class)
    public ModelAndView rejected(EnrollmentException failure) {
        return new ModelAndView("student/result", java.util.Map.of("message", failure.getMessage()), failure.status());
    }
    @ExceptionHandler(DataIntegrityViolationException.class)
    public ModelAndView changed(DataIntegrityViolationException failure) {
        return new ModelAndView("student/result", java.util.Map.of("message", "该学期已选该课程，或教学班信息已变化，请刷新后重试。"), HttpStatus.CONFLICT);
    }
}
