package com.ias.entitlement.api.web;

import com.ias.entitlement.api.security.IasUserPrincipal;
import com.ias.entitlement.api.sod.FourEyesService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class FourEyesController {

    private final FourEyesService fourEyesService;

    public FourEyesController(FourEyesService fourEyesService) {
        this.fourEyesService = fourEyesService;
    }

    @PostMapping("/policy/evaluate-4eyes")
    public ResponseEntity<?> evaluateFourEyes(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @RequestBody FourEyesService.FourEyesRequest request,
            HttpServletRequest httpRequest
    ) {
        FourEyesService.FourEyesEvaluationResult result = fourEyesService.evaluate(principal, request);
        if (result.allowed()) {
            return ResponseEntity.ok(result);
        }

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, result.reason());
        problem.setType(URI.create("https://ias.entitlement/errors/four-eyes-denied"));
        problem.setTitle("4-Eyes Policy Violation (" + result.rule() + ")");
        problem.setInstance(URI.create(httpRequest.getRequestURI()));
        problem.setProperty("capability", result.capability());
        problem.setProperty("missing", result.missing());
        problem.setProperty("reason", result.reason());
        problem.setProperty("mappingVersion", result.mappingVersion());
        problem.setProperty("rule", result.rule());
        problem.setProperty("makerId", result.makerId());
        problem.setProperty("actorId", result.actorId());

        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .body(problem);
    }

    @PostMapping("/protected/direct-issuance")
    public Map<String, Object> protectedDirectIssuance(@AuthenticationPrincipal IasUserPrincipal principal) {
        return Map.of(
                "status", "ALLOWED",
                "capability", "ui:menu:issuance:direct",
                "actor", principal.profile().loginId()
        );
    }

    @PostMapping("/protected/admin-action")
    public Map<String, Object> protectedAdminAction(@AuthenticationPrincipal IasUserPrincipal principal) {
        return Map.of(
                "status", "ALLOWED",
                "capability", "ui:action:admin:admin",
                "actor", principal.profile().loginId()
        );
    }

    @PostMapping("/protected/manual-trade")
    public Map<String, Object> protectedManualTrade(@AuthenticationPrincipal IasUserPrincipal principal) {
        return Map.of(
                "status", "ALLOWED",
                "capability", "ui:feature:manual-trade",
                "actor", principal.profile().loginId()
        );
    }
}
