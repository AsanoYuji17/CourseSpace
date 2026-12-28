package cn.edu.course.content;

import org.springframework.http.HttpStatus;

public class ContentException extends RuntimeException {
    private final HttpStatus status;
    public ContentException(HttpStatus status, String message) { super(message); this.status = status; }
    public HttpStatus status() { return status; }
}
