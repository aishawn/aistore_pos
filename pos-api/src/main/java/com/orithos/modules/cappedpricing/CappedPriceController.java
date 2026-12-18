package com.orithos.modules.cappedpricing;

import com.orithos.common.ApiResult;
import com.orithos.common.PageResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/capped-pricing")
public class CappedPriceController {

    private final CappedPriceService service;
    private final CappedPriceImportService importService;
    private final PermissionAccess permissions;

    public CappedPriceController(CappedPriceService service, CappedPriceImportService importService,
                                 PermissionAccess permissions) {
        this.service = service;
        this.importService = importService;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<PageResult<CappedPriceRow>> list(
            @Parameter(description = "PROVIDED, IMPORTED, or ALL (both); defaults to PROVIDED.")
            @RequestParam(required = false) String sourceType,
            @Parameter(description = "One-based page number; defaults to 1.")
            @RequestParam(defaultValue = "1") int page,
            @Parameter(description = "Maximum number of rows per page; defaults to 10.")
            @RequestParam(defaultValue = "10") int size) {
        permissions.requirePermission("stock.products.view");
        Long outletId = CurrentUser.outletId();
        if (outletId == null) {
            throw new BusinessException(40100, "Authenticated outlet is required.");
        }
        CappedPriceQuery q = new CappedPriceQuery();
        if (sourceType != null) {
            q.setSourceType(sourceType);
        }
        q.setPage(page);
        q.setSize(size);
        q.setOutletId(outletId);
        return ApiResult.ok(service.page(q));
    }

    @PatchMapping("/current-price")
    public ApiResult<Void> updateCurrentPrice(@RequestBody CappedPriceService.CurrentPriceUpdate body) {
        service.updateCurrentPrice(body.priceId(), body.price());
        return ApiResult.ok();
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResult<CappedPriceImportResult> importCsv(@RequestParam("file") MultipartFile file)
            throws IOException {
        return ApiResult.ok(importService.importCsv(file));
    }
}
