package cn.edu.course.enrollment;

import org.springframework.http.HttpStatus;

public class EnrollmentException extends RuntimeException {
    private final HttpStatus status;
    public EnrollmentException(HttpStatus status, String message) { super(message); this.status = status; }
    public HttpStatus status() { return status; }
}
