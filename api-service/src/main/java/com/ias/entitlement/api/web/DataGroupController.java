package com.ias.entitlement.api.web;

import com.ias.entitlement.api.admin.AdminDtos;
import com.ias.entitlement.api.admin.AdminProblemException;
import com.ias.entitlement.api.admin.DataGroupAdminService;
import com.ias.entitlement.api.admin.RegionEvaluationService;
import com.ias.entitlement.api.admin.UserFirmDirectoryService;
import com.ias.entitlement.api.security.IasUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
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
@RequestMapping("/api/v1/data-groups")
public class DataGroupController {

    private final DataGroupAdminService dataGroupAdminService;
    private final RegionEvaluationService regionEvaluationService;
    private final UserFirmDirectoryService userFirmDirectoryService;

    public DataGroupController(
            DataGroupAdminService dataGroupAdminService,
            RegionEvaluationService regionEvaluationService,
            UserFirmDirectoryService userFirmDirectoryService
    ) {
        this.dataGroupAdminService = dataGroupAdminService;
        this.regionEvaluationService = regionEvaluationService;
        this.userFirmDirectoryService = userFirmDirectoryService;
    }

    @GetMapping("/visibility-policy")
    public AdminDtos.DataGroupVisibilityPolicyDto getVisibilityPolicy(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @RequestParam(required = false) String firmId,
            @RequestParam(required = false) String userId,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String userType
    ) {
        if (firmId != null && !firmId.isBlank()) {
            return regionEvaluationService.evaluatePolicyForFirm(firmId.trim());
        }
        if (userId != null && !userId.isBlank()) {
            AdminDtos.UserDirectoryRecord user = userFirmDirectoryService.findUserRecord(userId.trim())
                    .orElseThrow(() -> AdminProblemException.notFound("user-not-found", "User '" + userId + "' was not found"));
            return regionEvaluationService.evaluatePolicyForUser(user);
        }
        if (region != null && !region.isBlank()) {
            String resolvedUserType = (userType != null && !userType.isBlank())
                    ? userType.trim()
                    : ("MFE_ADMIN_EXT".equalsIgnoreCase(principal.role()) ? "External" : "Internal");
            return regionEvaluationService.evaluatePolicy(region.trim(), resolvedUserType);
        }
        return regionEvaluationService.evaluatePolicyForCaller(principal);
    }

    @GetMapping
    public List<AdminDtos.DataGroupDto> listDataGroups(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @RequestParam(required = false) String staticDataType,
            @RequestParam(name = "q", required = false) String query
    ) {
        return dataGroupAdminService.listDataGroups(principal, staticDataType, query);
    }

    @PostMapping
    public ResponseEntity<AdminDtos.DataGroupDto> createDataGroup(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @RequestBody AdminDtos.DataGroupUpsertRequest request
    ) {
        AdminDtos.DataGroupDto created = dataGroupAdminService.createDataGroup(principal, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PutMapping("/{id}")
    public AdminDtos.DataGroupDto updateDataGroup(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String id,
            @RequestBody AdminDtos.DataGroupUpsertRequest request
    ) {
        return dataGroupAdminService.updateDataGroup(principal, id, request);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteDataGroup(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String id
    ) {
        dataGroupAdminService.deleteDataGroup(principal, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{id}/deactivate")
    public AdminDtos.DataGroupDto deactivateDataGroup(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String id
    ) {
        return dataGroupAdminService.deactivateDataGroup(principal, id);
    }
}
