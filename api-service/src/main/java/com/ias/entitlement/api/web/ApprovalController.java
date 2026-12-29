package com.ias.entitlement.api.web;

import com.ias.entitlement.api.admin.AdminDtos;
import com.ias.entitlement.api.admin.ApprovalQueueService;
import com.ias.entitlement.api.security.IasUserPrincipal;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1/approvals")
public class ApprovalController {

    private final ApprovalQueueService approvalQueueService;

    public ApprovalController(ApprovalQueueService approvalQueueService) {
        this.approvalQueueService = approvalQueueService;
    }

    @GetMapping("/pending")
    public List<AdminDtos.PendingApprovalItemDto> listPendingApprovals(
            @AuthenticationPrincipal IasUserPrincipal principal
    ) {
        return approvalQueueService.listPendingApprovals(principal);
    }

    @PostMapping("/{recordId}/approve")
    public AdminDtos.ApprovalActionResponse approve(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String recordId
    ) {
        return approvalQueueService.approve(principal, recordId);
    }

    @PostMapping("/{recordId}/reject")
    public AdminDtos.ApprovalActionResponse reject(
            @AuthenticationPrincipal IasUserPrincipal principal,
            @PathVariable String recordId
    ) {
        return approvalQueueService.reject(principal, recordId);
    }
}
