package com.ias.entitlement.api.security;

import com.ias.entitlement.contract.CapabilityRequest;
import com.ias.entitlement.contract.Decision;
import com.ias.entitlement.contract.EntitlementEvaluator;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import java.util.List;
import java.util.function.Supplier;

/**
 * Spring Security {@link AuthorizationManager} enforcing fail-closed user disablement first,
 * then delegating policy evaluation to the dynamically loaded {@link EntitlementEvaluator}.
 */
public class CapabilityAuthorizationManager implements AuthorizationManager<RequestAuthorizationContext> {

    public static final String ATTR_DENIED_CAPABILITY = "ias.security.denied.capability";
    public static final String ATTR_DENIED_DECISION = "ias.security.denied.decision";
    public static final String REASON_USER_DISABLED = "USER_DISABLED_BY_FIRM_ADMIN";

    private final EntitlementEvaluator evaluator;
    private final String requiredCapability;

    public CapabilityAuthorizationManager(EntitlementEvaluator evaluator, String requiredCapability) {
        this.evaluator = evaluator;
        this.requiredCapability = requiredCapability;
    }

    @Override
    public AuthorizationResult authorize(
            Supplier<? extends Authentication> authentication,
            RequestAuthorizationContext context
    ) {
        Authentication auth = authentication.get();
        if (auth == null || !auth.isAuthenticated() || !(auth.getPrincipal() instanceof IasUserPrincipal principal)) {
            return new AuthorizationDecision(false);
        }

        if (principal.disabled()) {
            Decision disabledDecision = Decision.deny(
                    List.of("user:not_disabled"),
                    REASON_USER_DISABLED,
                    evaluator.mappingVersion()
            );
            context.getRequest().setAttribute(ATTR_DENIED_CAPABILITY, requiredCapability);
            context.getRequest().setAttribute(ATTR_DENIED_DECISION, disabledDecision);
            return new AuthorizationDecision(false);
        }

        Decision decision = evaluator.evaluate(new CapabilityRequest(
                requiredCapability,
                principal.profile(),
                principal.eems(),
                principal.mfe()
        ));

        if (!decision.allowed()) {
            context.getRequest().setAttribute(ATTR_DENIED_CAPABILITY, requiredCapability);
            context.getRequest().setAttribute(ATTR_DENIED_DECISION, decision);
        }

        return new AuthorizationDecision(decision.allowed());
    }
}
