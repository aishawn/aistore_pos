package com.orithos.modules.ai.sommelier;

import com.orithos.common.ApiResult;
import com.orithos.modules.ai.report.TenantContextFactory;
import com.orithos.modules.ai.sommelier.dto.WineCatalogueResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only wine catalogue browse for staff: what the store knows about each
 * bottle, what is still missing, and a CSV checklist of the gaps.
 * No writes, no provider calls.
 */
@RestController
@RequestMapping("/api/ai/sommelier/catalogue")
public class WineCatalogueController {

    private final WineCatalogueService catalogueService;
    private final TenantContextFactory tenantContextFactory;

    public WineCatalogueController(WineCatalogueService catalogueService,
                                   TenantContextFactory tenantContextFactory) {
        this.catalogueService = catalogueService;
        this.tenantContextFactory = tenantContextFactory;
    }

    @GetMapping
    public ApiResult<WineCatalogueResponse> catalogue(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String missing,
            @RequestParam(required = false) String source,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return ApiResult.ok(catalogueService.browse(
                tenantContextFactory.fromSecurity(), q, missing, source, limit, offset));
    }

    /** Same filters as the page, exported as a spreadsheet checklist. */
    @GetMapping("/export")
    public ResponseEntity<String> export(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String missing,
            @RequestParam(required = false) String source) {
        String csv = catalogueService.exportCsv(
                tenantContextFactory.fromSecurity(), q, missing, source);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, "text/csv;charset=UTF-8")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"wine-catalogue.csv\"")
                .body(csv);
    }
}
