package com.ias.entitlement.api.web;

import com.ias.entitlement.api.admin.AdminDtos;
import com.ias.entitlement.api.admin.DataGroupAdminService;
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

    public DataGroupController(DataGroupAdminService dataGroupAdminService) {
        this.dataGroupAdminService = dataGroupAdminService;
    }

    @GetMapping
    public List<AdminDtos.DataGroupDto> listDataGroups(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String staticDataType,
            @RequestParam(name = "q", required = false) String query
    ) {
        return dataGroupAdminService.listDataGroups(principal, region, staticDataType, query);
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
