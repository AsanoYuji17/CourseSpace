package cn.edu.course.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.servlet.ModelAndView;

@ControllerAdvice
public class DatabaseErrorHandler {
    private static final Logger log = LoggerFactory.getLogger(DatabaseErrorHandler.class);

    @ExceptionHandler(DataAccessException.class)
    public ModelAndView databaseUnavailable(DataAccessException failure) {
        log.error("Course catalog query failed", failure);
        return new ModelAndView("error/database", HttpStatus.SERVICE_UNAVAILABLE);
    }
}
