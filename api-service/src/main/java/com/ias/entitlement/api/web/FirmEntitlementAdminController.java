package com.ias.entitlement.api.web;

import com.ias.entitlement.api.admin.AdminDtos;
import com.ias.entitlement.api.admin.FirmAndUserEntitlementService;
import com.ias.entitlement.api.security.IasUserPrincipal;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class FirmEntitlementAdminController {

    private final FirmAndUserEntitlementService entitlementService;

    @GetMapping("/firms/{firmId}/settings")
    public AdminDtos.FirmSummaryDto getFirmSettings(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String firmId
    ) {
        return entitlementService.getFirmSettings(principal, firmId);
    }

    @PutMapping("/firms/{firmId}/settings")
    public AdminDtos.FirmSummaryDto updateFirmSettings(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String firmId,
            @Valid @RequestBody AdminDtos.UpdateFirmSettingsRequest request
    ) {
        return entitlementService.updateFirmSettings(principal, firmId, request);
    }

    @GetMapping("/firms/{firmId}/entitlements")
    public AdminDtos.FirmEntitlementsResponse getFirmEntitlements(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String firmId
    ) {
        return entitlementService.getFirmEntitlements(principal, firmId);
    }

    @PutMapping("/firms/{firmId}/entitlements")
    public AdminDtos.FirmEntitlementsResponse updateFirmEntitlements(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String firmId,
            @RequestBody AdminDtos.UpdateEntitlementsRequest request
    ) {
        return entitlementService.updateFirmEntitlements(principal, firmId, request);
    }

    @GetMapping("/users/{userId}/entitlements")
    public AdminDtos.UserEntitlementsResponse getUserEntitlements(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String userId
    ) {
        return entitlementService.getUserEntitlements(principal, userId);
    }

    @PutMapping("/users/{userId}/entitlements")
    public AdminDtos.UserEntitlementsResponse updateUserEntitlements(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String userId,
            @RequestBody AdminDtos.UpdateEntitlementsRequest request
    ) {
        return entitlementService.updateUserEntitlements(principal, userId, request);
    }

    @PutMapping("/users/{userId}/ext-changes")
    public AdminDtos.ExternalUserChangesResponse submitExternalUserChanges(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String userId,
            @Valid @RequestBody AdminDtos.ExternalUserChangesRequest request
    ) {
        return entitlementService.submitExternalUserChanges(principal, userId, request);
    }

    @GetMapping("/assignments/data-groups")
    public List<AdminDtos.DataGroupAssignmentDto> listAssignments(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @RequestParam(required = false) String firmId,
            @RequestParam(required = false) String userId
    ) {
        return entitlementService.listAssignments(principal, firmId, userId);
    }

    @PostMapping("/assignments/data-groups")
    public AdminDtos.DataGroupAssignmentDto assignDataGroup(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @Valid @RequestBody AdminDtos.DataGroupAssignmentRequest request
    ) {
        return entitlementService.assignDataGroup(principal, request);
    }

    @PostMapping("/users/{userId}/disable")
    public AdminDtos.DisableUserResponse disableUser(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String userId
    ) {
        return entitlementService.disableFirmUser(principal, userId);
    }
}
