package com.ias.entitlement.api.local;

import com.ias.entitlement.api.eems.EemsPayloadProvider;
import com.ias.entitlement.api.mfe.MfeContextService;
import com.ias.entitlement.api.security.IasAuthenticationFilter;
import com.ias.entitlement.api.security.IasUserPrincipal;
import com.ias.entitlement.contract.EemsPayload;
import com.ias.entitlement.contract.MfeContext;
import com.ias.entitlement.contract.UserProfile;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Local/test header-based authentication filter.
 * Accepts {@code X-User-LoginId}, {@code X-User-Location}, and {@code X-App-Name}.
 * Lives exclusively in {@code src/test} and is never packaged in the production JAR.
 */
@Component
@ConditionalOnProperty(name = "ias.local-mocks.enabled", havingValue = "true")
public class LocalHeaderAuthFilter extends OncePerRequestFilter implements IasAuthenticationFilter {

    public static final String HEADER_LOGIN_ID = "X-User-LoginId";
    public static final String HEADER_LOCATION = "X-User-Location";
    public static final String HEADER_APP_NAME = "X-App-Name";

    private final EemsPayloadProvider eemsPayloadProvider;
    private final MfeContextService mfeContextService;

    public LocalHeaderAuthFilter(EemsPayloadProvider eemsPayloadProvider, MfeContextService mfeContextService) {
        this.eemsPayloadProvider = eemsPayloadProvider;
        this.mfeContextService = mfeContextService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String loginId = request.getHeader(HEADER_LOGIN_ID);
        if (loginId != null && !loginId.isBlank() && SecurityContextHolder.getContext().getAuthentication() == null) {
            String location = headerOrDefault(request, HEADER_LOCATION, "EMEA");
            String appName = headerOrDefault(request, HEADER_APP_NAME, "IAS");

            UserProfile profile = new UserProfile(loginId.trim(), location, appName);
            EemsPayload eems = eemsPayloadProvider.fetch(appName, profile.loginId());
            boolean disabled = mfeContextService.isUserDisabled(profile.loginId());
            MfeContext mfe = disabled ? MfeContext.empty() : mfeContextService.loadForUser(profile.loginId());

            IasUserPrincipal principal = new IasUserPrincipal(profile, eems, mfe, disabled);
            UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    List.of(new SimpleGrantedAuthority("ROLE_USER"))
            );
            SecurityContextHolder.getContext().setAuthentication(auth);
        }

        filterChain.doFilter(request, response);
    }

    private static String headerOrDefault(HttpServletRequest request, String header, String defaultValue) {
        String value = request.getHeader(header);
        return (value == null || value.isBlank()) ? defaultValue : value.trim();
    }
}
