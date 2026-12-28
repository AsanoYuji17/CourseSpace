package cn.edu.course.grading;

import cn.edu.course.identity.SignedInUser;
import cn.edu.course.teaching.TeachingClassKey;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class GradeController {
    private final GradeService service;
    public GradeController(GradeService service) { this.service = service; }
    @ModelAttribute
    public void noCache(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }
    @GetMapping("/teacher/classes")
    public String classes(Model model) { model.addAttribute("rows", service.classes()); return "grades/classes"; }
    @GetMapping("/teacher/classes/{term}/{course}/{number}")
    public String roster(@PathVariable String term, @PathVariable String course, @PathVariable String number, Model model) {
        var row = service.teachingClass(key(term, course, number));
        model.addAttribute("row", row); model.addAttribute("members", service.roster(row.key())); return "grades/roster";
    }
    @GetMapping("/teacher/classes/{term}/{course}/{number}/students/{student}/grade")
    public String gradeForm(@PathVariable String term, @PathVariable String course, @PathVariable String number, @PathVariable String student, Model model) {
        return form(service.entry(key(term, course, number), student), "", model);
    }
    @PostMapping("/teacher/classes/{term}/{course}/{number}/students/{student}/grade/confirm")
    public String confirm(@PathVariable String term, @PathVariable String course, @PathVariable String number, @PathVariable String student,
                          @RequestParam(required=false) String grade, Model model, HttpServletResponse response) {
        var entry = service.entry(key(term, course, number), student);
        try { model.addAttribute("grade", service.validateGrade(grade)); }
        catch (GradeException failure) {
            if (failure.status() != HttpStatus.BAD_REQUEST) throw failure;
            response.setStatus(400); model.addAttribute("error", failure.getMessage()); return form(entry, grade, model);
        }
        model.addAttribute("entry", entry); return "grades/confirm";
    }
    @PostMapping("/teacher/classes/{term}/{course}/{number}/students/{student}/grade")
    public String record(@PathVariable String term, @PathVariable String course, @PathVariable String number, @PathVariable String student,
                         @RequestParam(required=false) String grade, RedirectAttributes flash) {
        service.record(key(term, course, number), student, grade);
        flash.addFlashAttribute("message", "最终成绩已录入，不能修改或覆盖。");
        return "redirect:/teacher/classes/" + term + "/" + course + "/" + number;
    }
    @GetMapping("/student/grades")
    public String mine(Model model) { model.addAttribute("rows", service.mine()); return "grades/mine"; }
    private String form(GradeRows.Entry entry, String grade, Model model) {
        model.addAttribute("entry", entry); model.addAttribute("grade", grade); return "grades/form";
    }
    private static TeachingClassKey key(String term, String course, String number) { return new TeachingClassKey(term, course, number); }
    @ExceptionHandler(GradeException.class)
    public ModelAndView rejected(GradeException failure, @AuthenticationPrincipal SignedInUser user) {
        return new ModelAndView("grades/result", Map.of("message", failure.getMessage()), failure.status()).addObject("currentUser", user);
    }
}
