package com.orithos.modules.stocklist;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.common.PageResult;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/stock-list")
public class StockListController {

    private final StockListService service;
    private final PermissionAccess permissions;

    public StockListController(StockListService service, PermissionAccess permissions) {
        this.service = service;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<PageResult<StockListRow>> list(@ParameterObject StockListQuery q) {
        permissions.requirePermission("stock.products.view");
        Scope scope = applyScope(q);
        q.setPage(Math.max(1, q.getPage()));
        q.setSize(Math.max(1, Math.min(q.getSize(), 200)));
        var items = service.page(q);
        return ApiResult.ok(PageResult.of(items, service.count(q), q.getPage(), q.getSize()));
    }

    @GetMapping("/export")
    public ResponseEntity<byte[]> export(@ParameterObject StockListQuery q) {
        permissions.requirePermission("stock.products.view");
        applyScope(q);
        byte[] csv = service.exportCsv(q);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"stock-list.csv\"")
                .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
                .body(csv);
    }

    @PatchMapping("/{id}")
    public ApiResult<Void> update(@PathVariable Long id, @RequestBody StockListService.StockListUpdate body) {
        permissions.requirePermission("stock.products.edit");
        Scope scope = currentScope();
        service.updateRow(id, body, scope.vendorId(), scope.outletId());
        return ApiResult.ok();
    }

    private static Scope applyScope(StockListQuery q) {
        Scope scope = currentScope();
        q.setVendorId(scope.vendorId());
        q.setOutletId(scope.outletId());
        return scope;
    }

    private static Scope currentScope() {
        Long vendorId = CurrentUser.vendorId();
        Long outletId = CurrentUser.outletId();
        if (vendorId == null || outletId == null) {
            throw new BusinessException(40100, "Authenticated vendor and outlet are required.");
        }
        return new Scope(vendorId, outletId);
    }

    private record Scope(Long vendorId, Long outletId) {
    }
}
