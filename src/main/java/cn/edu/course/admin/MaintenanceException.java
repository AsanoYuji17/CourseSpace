package cn.edu.course.admin;

import org.springframework.http.HttpStatus;

public class MaintenanceException extends RuntimeException {
    private final HttpStatus status;
    public MaintenanceException(HttpStatus status, String message) { super(message); this.status = status; }
    public HttpStatus status() { return status; }
}
