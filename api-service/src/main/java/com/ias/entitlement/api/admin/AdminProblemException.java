package com.ias.entitlement.api.admin;

import org.springframework.http.HttpStatus;

import java.util.Map;

/**
 * Structured domain exception translated into RFC 9457 {@code application/problem+json} responses.
 */
public class AdminProblemException extends RuntimeException {

    private final HttpStatus status;
    private final String errorCode;
    private final String title;
    private final Map<String, Object> properties;

    public AdminProblemException(
            HttpStatus status,
            String errorCode,
            String title,
            String detail,
            Map<String, Object> properties
    ) {
        super(detail);
        this.status = status;
        this.errorCode = errorCode;
        this.title = title;
        this.properties = properties == null ? Map.of() : Map.copyOf(properties);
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

    public HttpStatus status() {
        return status;
    }

    public String errorCode() {
        return errorCode;
    }

    public String title() {
        return title;
    }

    public Map<String, Object> properties() {
        return properties;
    }
}
