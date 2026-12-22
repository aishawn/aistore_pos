package com.orithos.modules.integration.connector;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import com.orithos.modules.workspace.AiTrialService;
import com.orithos.modules.workspace.AuthorityEpochService;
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
import java.util.Map;

/** Store-admin configuration for username/password data sources. */
@RestController
@RequestMapping("/api/integrations/connectors")
public class ConnectorController {
    public record MapProductRequest(
            @io.swagger.v3.oas.annotations.media.Schema(description = "Orithos product identifier.", example = "42")
            Long productId) {}

    private final ConnectorService service;
    private final ConnectorSalesImportService salesImport;
    private final ConnectorCatalogImportService catalogImport;
    private final ConnectorReadinessService readiness;
    private final AiTrialService aiTrial;
    private final AuthorityEpochService authority;
    private final ConnectorAdapterCatalog catalog;
    private final PermissionAccess permissions;

    public ConnectorController(ConnectorService service, ConnectorSalesImportService salesImport,
                               ConnectorCatalogImportService catalogImport,
                               ConnectorReadinessService readiness, AiTrialService aiTrial,
                               AuthorityEpochService authority, ConnectorAdapterCatalog catalog,
                               PermissionAccess permissions) {
        this.service = service;
        this.salesImport = salesImport;
        this.catalogImport = catalogImport;
        this.readiness = readiness;
        this.aiTrial = aiTrial;
        this.authority = authority;
        this.catalog = catalog;
        this.permissions = permissions;
    }

    @GetMapping("/adapters")
    public ApiResult<List<Map<String, Object>>> adapters() {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(catalog.manifest());
    }

    @GetMapping("/sources")
    public ApiResult<List<Map<String, Object>>> sources() {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.listSources(vendorId(), CurrentUser.outletId()));
    }

    @PostMapping("/sources")
    public ApiResult<Map<String, Object>> create(@RequestBody ConnectorService.SourceRequest request) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.createSource(request, vendorId(), CurrentUser.outletId(), CurrentUser.id()));
    }

    @GetMapping("/sources/{id}")
    public ApiResult<Map<String, Object>> source(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.getSource(id, vendorId(), CurrentUser.outletId()));
    }

    @PutMapping("/sources/{id}")
    public ApiResult<Map<String, Object>> update(@PathVariable long id,
                                                 @RequestBody ConnectorService.SourceRequest request) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.updateSource(id, request, vendorId(), CurrentUser.outletId(), CurrentUser.id()));
    }

    @DeleteMapping("/sources/{id}")
    public ApiResult<Void> delete(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        service.deleteSource(id, vendorId(), CurrentUser.outletId());
        return ApiResult.ok();
    }

    @PostMapping("/sources/{id}/test")
    public ApiResult<Map<String, Object>> test(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.queueRun(id, "TEST", vendorId(), CurrentUser.outletId()));
    }

    @PostMapping("/sources/{id}/sync")
    public ApiResult<Map<String, Object>> sync(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.queueRun(id, "MANUAL", vendorId(), CurrentUser.outletId()));
    }

    @PostMapping("/sources/{id}/pause")
    public ApiResult<Map<String, Object>> pause(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.pauseSource(id, vendorId(), CurrentUser.outletId()));
    }

    @PostMapping("/sources/{id}/resume")
    public ApiResult<Map<String, Object>> resume(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.enableSource(id, vendorId(), CurrentUser.outletId()));
    }

    @GetMapping("/sources/{id}/runs")
    public ApiResult<List<Map<String, Object>>> runs(@PathVariable long id,
                                                     @RequestParam(defaultValue = "20") int limit) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.listRuns(id, vendorId(), CurrentUser.outletId(), limit));
    }

    @GetMapping("/runs/{runId}")
    public ApiResult<Map<String, Object>> run(@PathVariable long runId) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.getRun(runId, vendorId(), CurrentUser.outletId()));
    }

    @GetMapping("/sources/{id}/products")
    public ApiResult<Map<String, Object>> products(@PathVariable long id,
                                                   @RequestParam(required = false) String q,
                                                   @RequestParam(required = false) Boolean mapped,
                                                   @RequestParam(defaultValue = "50") int limit,
                                                   @RequestParam(defaultValue = "0") int offset) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.listStagedProducts(id, vendorId(), CurrentUser.outletId(),
                q, mapped, limit, offset));
    }

    @PutMapping("/sources/{id}/products/{externalProductId}/mapping")
    public ApiResult<Map<String, Object>> mapProduct(@PathVariable long id,
                                                     @PathVariable String externalProductId,
                                                     @RequestBody MapProductRequest request) {
        permissions.requirePermission("settings.integrations");
        if (request == null || request.productId() == null) {
            throw new BusinessException(40000, "A productId is required.");
        }
        return ApiResult.ok(service.mapProduct(id, externalProductId, request.productId(),
                vendorId(), CurrentUser.outletId(), CurrentUser.id()));
    }

    @DeleteMapping("/sources/{id}/products/{externalProductId}/mapping")
    public ApiResult<Void> unmapProduct(@PathVariable long id, @PathVariable String externalProductId) {
        permissions.requirePermission("settings.integrations");
        service.unmapProduct(id, externalProductId, vendorId(), CurrentUser.outletId());
        return ApiResult.ok();
    }

    @PostMapping("/sources/{id}/products/{externalProductId}/create")
    public ApiResult<Map<String, Object>> createProduct(@PathVariable long id,
                                                        @PathVariable String externalProductId) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.createProductFromStaged(id, externalProductId,
                vendorId(), CurrentUser.outletId(), CurrentUser.id()));
    }

    @PostMapping("/sources/{id}/products/match-barcodes")
    public ApiResult<Map<String, Object>> matchProducts(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.matchProductsByBarcode(id, vendorId(),
                CurrentUser.outletId(), CurrentUser.id()));
    }

    @PostMapping("/sources/{id}/import/inventory")
    public ApiResult<Map<String, Object>> importInventory(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        authority.claimExternalAuthority(vendorId(), CurrentUser.outletId(), id);
        Map<String, Object> result = service.importInventory(id, vendorId(),
                CurrentUser.outletId(), CurrentUser.id());
        aiTrial.maybeStartTrial(CurrentUser.outletId(), vendorId());
        return ApiResult.ok(result);
    }

    /**
     * Promote already-synchronised external sales to the canonical sale facts
     * used by AI inventory advice. Only available while the outlet is AI-only;
     * no payments, register sessions or stock movements are created.
     */
    @PostMapping("/sources/{id}/import/sales")
    public ApiResult<Map<String, Object>> importSales(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        authority.claimExternalAuthority(vendorId(), CurrentUser.outletId(), id);
        Map<String, Object> result = salesImport.importSales(id, vendorId(),
                CurrentUser.outletId(), CurrentUser.id());
        aiTrial.maybeStartTrial(CurrentUser.outletId(), vendorId());
        return ApiResult.ok(result);
    }

    /**
     * Mirror external shelf price, unit cost and tax into the native product
     * (read-only while AI-only). Valid tax+price activates the product for AI
     * pricing advice and a later cutover; missing values are never invented.
     */
    @PostMapping("/sources/{id}/import/products")
    public ApiResult<Map<String, Object>> importProducts(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        authority.claimExternalAuthority(vendorId(), CurrentUser.outletId(), id);
        Map<String, Object> result = catalogImport.importProducts(id, vendorId(), CurrentUser.outletId(), CurrentUser.id());
        aiTrial.maybeStartTrial(CurrentUser.outletId(), vendorId());
        return ApiResult.ok(result);
    }

    /** Per-capability truth about what imported data is actually usable by AI. */
    @GetMapping("/sources/{id}/readiness")
    public ApiResult<Map<String, Object>> readiness(@PathVariable long id) {
        permissions.requirePermission("settings.integrations");
        Map<String, Object> result = readiness.readiness(id, vendorId(), CurrentUser.outletId());
        aiTrial.maybeStartTrial(CurrentUser.outletId(), vendorId());
        return ApiResult.ok(result);
    }

    @GetMapping("/sources/{id}/imports")
    public ApiResult<List<Map<String, Object>>> imports(@PathVariable long id,
                                                        @RequestParam(defaultValue = "20") int limit) {
        permissions.requirePermission("settings.integrations");
        return ApiResult.ok(service.listImports(id, vendorId(), CurrentUser.outletId(), limit));
    }

    private long vendorId() {
        Long vendorId = CurrentUser.vendorId();
        if (vendorId == null) {
            throw new BusinessException(40100, "Authenticated vendor is required.");
        }
        return vendorId;
    }
}
