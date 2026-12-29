package com.ias.entitlement.api.eems;

import com.ias.entitlement.contract.EemsPayload;

/**
 * Profile-driven EEMS entitlement payload provider.
 * Local/test profiles load JSON fixtures; prod/openshift calls the internal EEMS REST endpoint.
 */
public interface EemsPayloadProvider {

    EemsPayload fetch(String appName, String loginId);
}
