package cn.edu.course.identity;

import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@ControllerAdvice
public class IdentityViewAdvice {
    @ModelAttribute("currentUser")
    public SignedInUser currentUser(@AuthenticationPrincipal SignedInUser user) { return user; }

    /** Exception views may not retain the controller model; no database lookup is needed. */
    public SignedInUser getSignedInUser() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getPrincipal() instanceof SignedInUser user ? user : null;
    }

    public String getNavigationKey() {
        return RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                ? activeNavigation(attributes.getRequest()) : "";
    }

    @ModelAttribute("activeNav")
    public String activeNavigation(HttpServletRequest request) {
        String path = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI) instanceof String original
                ? original : request.getRequestURI();
        String context = request.getContextPath();
        if (!context.isEmpty() && path.startsWith(context + "/")) path = path.substring(context.length());
        if (path.equals("/courses")) return "catalog";
        if (path.equals("/login")) return "login";
        SignedInUser user = getSignedInUser();
        if (user == null) return "";
        if (path.equals(user.getRole().getHomePath())) return "profile";
        if (user.getRole() == AccountRole.TEACHER) {
            if (within(path, "/teacher/courses")) return "content";
            if (within(path, "/teacher/classes")) return "classes";
        } else if (user.getRole() == AccountRole.STUDENT) {
            if (within(path, "/student/classes")) return "classes";
            if (within(path, "/student/enrollments")) return "enrollments";
            if (within(path, "/student/grades")) return "grades";
            if (within(path, "/student/courses")) return path.endsWith("/outline") ? "classes" : "enrollments";
        }
        return "";
    }

    private static boolean within(String path, String prefix) {
        return path.equals(prefix) || path.startsWith(prefix + "/");
    }
}
