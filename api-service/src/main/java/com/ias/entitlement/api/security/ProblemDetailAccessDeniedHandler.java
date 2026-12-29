package com.ias.entitlement.api.security;

import com.ias.entitlement.contract.Decision;
import com.ias.entitlement.contract.EntitlementEvaluator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.util.List;

/**
 * RFC 9457 {@link ProblemDetail} {@link AccessDeniedHandler} returning HTTP 403 Forbidden
 * with structured policy details ({@code capability}, {@code missing}, {@code reason}, {@code mappingVersion}).
 */
@Component
public class ProblemDetailAccessDeniedHandler implements AccessDeniedHandler {

    private final ObjectMapper objectMapper;
    private final EntitlementEvaluator evaluator;

    public ProblemDetailAccessDeniedHandler(ObjectMapper objectMapper, EntitlementEvaluator evaluator) {
        this.objectMapper = objectMapper;
        this.evaluator = evaluator;
    }

    @Override
    public void handle(
            HttpServletRequest request,
            HttpServletResponse response,
            AccessDeniedException accessDeniedException
    ) throws IOException {
        String capability = (String) request.getAttribute(CapabilityAuthorizationManager.ATTR_DENIED_CAPABILITY);
        Decision decision = (Decision) request.getAttribute(CapabilityAuthorizationManager.ATTR_DENIED_DECISION);

        String reason = decision != null ? decision.reason() : accessDeniedException.getMessage();
        List<String> missing = decision != null ? decision.missing() : List.of();
        String mappingVersion = decision != null ? decision.mappingVersion() : evaluator.mappingVersion();

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, reason);
        problem.setType(URI.create("https://ias.entitlement/errors/capability-denied"));
        problem.setTitle("Entitlement Policy Denied");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("capability", capability != null ? capability : "unknown");
        problem.setProperty("missing", missing);
        problem.setProperty("reason", reason);
        problem.setProperty("mappingVersion", mappingVersion);

        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        objectMapper.writeValue(response.getOutputStream(), problem);
    }
}
