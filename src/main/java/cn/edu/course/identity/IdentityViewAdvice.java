package cn.edu.course.identity;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

@ControllerAdvice
public class IdentityViewAdvice {
    @ModelAttribute("currentUser")
    public SignedInUser currentUser(@AuthenticationPrincipal SignedInUser user) { return user; }
}
