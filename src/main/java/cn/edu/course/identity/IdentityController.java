package cn.edu.course.identity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class IdentityController {
    @GetMapping("/login")
    public String login(@AuthenticationPrincipal SignedInUser user) {
        return user == null ? "login" : "redirect:" + user.getRole().getHomePath();
    }

    @GetMapping("/home")
    public String home(@AuthenticationPrincipal SignedInUser user) {
        return "redirect:" + user.getRole().getHomePath();
    }

    @GetMapping({"/admin", "/teacher", "/student"})
    public String roleHome() { return "identity/home"; }
}
