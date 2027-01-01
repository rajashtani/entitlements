package com.ias.entitlement.api.web;

import com.ias.entitlement.api.admin.AdminDtos;
import com.ias.entitlement.api.admin.StaticDataProvider;
import com.ias.entitlement.api.admin.UserFirmDirectoryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/v1")
public class StaticDataController {

    private final StaticDataProvider staticDataProvider;
    private final UserFirmDirectoryService directoryService;

    public StaticDataController(
            StaticDataProvider staticDataProvider,
            UserFirmDirectoryService directoryService
    ) {
        this.staticDataProvider = staticDataProvider;
        this.directoryService = directoryService;
    }

    @GetMapping("/static-data/{type}")
    public List<AdminDtos.StaticDataItemDto> getStaticData(
            @PathVariable String type,
            @RequestParam(required = false) String region,
            @RequestParam(name = "q", required = false) String query
    ) {
        return staticDataProvider.getItems(type, region, query);
    }

    @GetMapping("/entitlement-definitions")
    public AdminDtos.EntitlementCatalogResponse getEntitlementCatalog() {
        return directoryService.getEntitlementCatalog();
    }
}
