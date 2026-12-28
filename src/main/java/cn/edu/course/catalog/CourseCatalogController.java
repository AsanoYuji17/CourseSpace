package cn.edu.course.catalog;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class CourseCatalogController {
    private final CourseCatalogService service;

    public CourseCatalogController(CourseCatalogService service) {
        this.service = service;
    }

    @GetMapping("/")
    public String home() {
        return "redirect:/courses";
    }

    @GetMapping("/courses")
    public String courses(Model model) {
        model.addAttribute("classes", service.listClasses());
        return "courses";
    }
}
