package com.ias.entitlement.api.eems;

import com.ias.entitlement.contract.EemsPayload;

/**
 * EEMS entitlement payload provider contract.
 * Defaults to {@link RestEemsPayloadProvider}; local/test runs may substitute a mock implementation.
 */
public interface EemsPayloadProvider {

    EemsPayload fetch(String appName, String loginId);
}
