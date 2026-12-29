package com.ias.entitlement.api.admin;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.net.URI;

/**
 * Translates {@link AdminProblemException} into RFC 9457 {@link ProblemDetail} JSON responses.
 */
@RestControllerAdvice
public class AdminExceptionHandler {

    @ExceptionHandler(AdminProblemException.class)
    public ResponseEntity<ProblemDetail> handleAdminProblem(
            AdminProblemException ex,
            HttpServletRequest request
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.status(), ex.getMessage());
        problem.setType(URI.create("https://ias.entitlement/errors/" + ex.errorCode()));
        problem.setTitle(ex.title());
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("errorCode", ex.errorCode());
        problem.setProperty("reason", ex.getMessage());
        ex.properties().forEach(problem::setProperty);

        return ResponseEntity.status(ex.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }
}
