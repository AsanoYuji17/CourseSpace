package cn.edu.course.grading;

import org.springframework.http.HttpStatus;

public class GradeException extends RuntimeException {
    private final HttpStatus status;
    public GradeException(HttpStatus status, String message) { super(message); this.status = status; }
    public HttpStatus status() { return status; }
}
