package com.ias.entitlement.api.admin;

import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.ErrorResponseException;

import java.net.URI;
import java.util.Map;

/**
 * Structured domain exception rendered natively as RFC 9457 {@code application/problem+json}
 * via Spring's {@link ErrorResponseException} support.
 */
public class AdminProblemException extends ErrorResponseException {

    public AdminProblemException(
            HttpStatus status,
            String errorCode,
            String title,
            String detail,
            Map<String, Object> properties
    ) {
        super(status, buildProblemDetail(status, errorCode, title, detail, properties), null);
    }

    private static ProblemDetail buildProblemDetail(
            HttpStatus status,
            String errorCode,
            String title,
            String detail,
            Map<String, Object> properties
    ) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("https://ias.entitlement/errors/" + errorCode));
        problem.setTitle(title);
        problem.setProperty("errorCode", errorCode);
        problem.setProperty("reason", detail);
        if (properties != null) {
            properties.forEach(problem::setProperty);
        }
        return problem;
    }

    public static AdminProblemException badRequest(String errorCode, String detail) {
        return new AdminProblemException(HttpStatus.BAD_REQUEST, errorCode, "Invalid Admin Request", detail, Map.of());
    }

    public static AdminProblemException badRequest(String errorCode, String detail, Map<String, Object> props) {
        return new AdminProblemException(HttpStatus.BAD_REQUEST, errorCode, "Invalid Admin Request", detail, props);
    }

    public static AdminProblemException forbidden(String errorCode, String detail) {
        return new AdminProblemException(HttpStatus.FORBIDDEN, errorCode, "Admin Policy Forbidden", detail, Map.of());
    }

    public static AdminProblemException forbidden(String errorCode, String detail, Map<String, Object> props) {
        return new AdminProblemException(HttpStatus.FORBIDDEN, errorCode, "Admin Policy Forbidden", detail, props);
    }

    public static AdminProblemException notFound(String errorCode, String detail) {
        return new AdminProblemException(HttpStatus.NOT_FOUND, errorCode, "Resource Not Found", detail, Map.of());
    }

    public static AdminProblemException conflict(String errorCode, String detail) {
        return new AdminProblemException(HttpStatus.CONFLICT, errorCode, "Admin Lifecycle Conflict", detail, Map.of());
    }
}
