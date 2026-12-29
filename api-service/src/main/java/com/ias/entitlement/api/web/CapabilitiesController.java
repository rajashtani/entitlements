package com.ias.entitlement.api.web;

import com.ias.entitlement.api.mfe.MfeContextService;
import com.ias.entitlement.api.security.CapabilityAuthorizationManager;
import com.ias.entitlement.api.security.IasUserPrincipal;
import com.ias.entitlement.contract.CapabilityRequest;
import com.ias.entitlement.contract.Decision;
import com.ias.entitlement.contract.EemsPayload;
import com.ias.entitlement.contract.EntitlementEvaluator;
import com.ias.entitlement.contract.MfeContext;
import com.ias.entitlement.contract.UserProfile;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/me")
public class CapabilitiesController {

    private final EntitlementEvaluator evaluator;
    private final MfeContextService mfeContextService;

    public CapabilitiesController(EntitlementEvaluator evaluator, MfeContextService mfeContextService) {
        this.evaluator = evaluator;
        this.mfeContextService = mfeContextService;
    }

    @GetMapping("/capabilities")
    public CapabilitiesResponse getCapabilities(@AuthenticationPrincipal IasUserPrincipal principal) {
        boolean isDisabled = principal.disabled() || mfeContextService.isUserDisabled(principal.profile().loginId());
        Map<String, Decision> decisions = new LinkedHashMap<>();

        if (isDisabled) {
            for (String capability : evaluator.registeredCapabilities()) {
                decisions.put(
                        capability,
                        Decision.deny(
                                List.of("user:not_disabled"),
                                CapabilityAuthorizationManager.REASON_USER_DISABLED,
                                evaluator.mappingVersion()
                        )
                );
            }
            return new CapabilitiesResponse(
                    principal.profile(),
                    principal.eems(),
                    MfeContext.empty(),
                    decisions,
                    evaluator.mappingVersion(),
                    true
            );
        }

        for (String capability : evaluator.registeredCapabilities()) {
            Decision decision = evaluator.evaluate(new CapabilityRequest(
                    capability,
                    principal.profile(),
                    principal.eems(),
                    principal.mfe()
            ));
            decisions.put(capability, decision);
        }

        return new CapabilitiesResponse(
                principal.profile(),
                principal.eems(),
                principal.mfe(),
                decisions,
                evaluator.mappingVersion(),
                false
        );
    }

    public record CapabilitiesResponse(
            UserProfile profile,
            EemsPayload eems,
            MfeContext mfe,
            Map<String, Decision> decisions,
            String mappingVersion,
            boolean userDisabled
    ) {
    }
}
