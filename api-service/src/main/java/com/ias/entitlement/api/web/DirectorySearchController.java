package com.ias.entitlement.api.web;

import com.ias.entitlement.api.admin.AdminDtos;
import com.ias.entitlement.api.admin.UserFirmDirectoryService;
import com.ias.entitlement.api.security.IasUserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class DirectorySearchController {

    private final UserFirmDirectoryService directoryService;

    public DirectorySearchController(UserFirmDirectoryService directoryService) {
        this.directoryService = directoryService;
    }

    @GetMapping("/users/search")
    public List<AdminDtos.UserSearchResultDto> searchUsers(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(name = "userType", required = false) String userType
    ) {
        return directoryService.searchUsers(principal, query, userType);
    }

    @GetMapping("/firms/search")
    public List<AdminDtos.FirmSummaryDto> searchFirms(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @RequestParam(name = "q", required = false) String query
    ) {
        return directoryService.searchFirms(principal, query);
    }

    @GetMapping("/firms")
    public List<AdminDtos.FirmSummaryDto> listFirms(
            @AuthenticationPrincipal IasUserPrincipal principal
    ) {
        return directoryService.listFirms(principal);
    }

    @GetMapping("/firms/{firmId}/users")
    public List<AdminDtos.UserSearchResultDto> listFirmUsers(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String firmId
    ) {
        return directoryService.listFirmUsers(principal, firmId);
    }
}
