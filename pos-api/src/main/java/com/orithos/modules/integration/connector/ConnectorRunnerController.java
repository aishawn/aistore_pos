package com.orithos.modules.integration.connector;

import com.orithos.common.ApiResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/** Service-to-service API used by the isolated connector-runner process. */
@RestController
@RequestMapping("/api/integrations/connectors/runner")
public class ConnectorRunnerController {
    private static final Logger log = LoggerFactory.getLogger(ConnectorRunnerController.class);

    private final ConnectorService service;
    private final ConnectorTenantExecutor tenants;
    private final String runnerToken;

    public ConnectorRunnerController(ConnectorService service, ConnectorTenantExecutor tenants,
                                     @Value("${CONNECTOR_RUNNER_TOKEN:${SHOPFRONT_INTEGRATION_TOKEN:}}")
                                     String runnerToken) {
        this.service = service;
        this.tenants = tenants;
        this.runnerToken = runnerToken == null ? "" : runnerToken;
    }

    @PostMapping("/claim")
    public ApiResult<Map<String, Object>> claim(
            @RequestHeader(value = "X-Connector-Runner-Token", required = false) String supplied) {
        requireRunner(supplied);
        AtomicReference<Map<String, Object>> found = new AtomicReference<>();
        tenants.forEachVendor(vendorId -> {
            if (found.get() != null) return;
            try {
                Map<String, Object> job = service.claimForVendor(vendorId);
                if (job != null) found.set(job);
            } catch (RuntimeException error) {
                // One shard failing must not prevent another shard's run from being claimed.
                log.warn("Connector claim failed vendorId={} exceptionType={}",
                        vendorId, error.getClass().getSimpleName());
            }
        });
        return ApiResult.ok(found.get());
    }

    @PostMapping("/runs/{runId}/heartbeat")
    public ApiResult<Map<String, Object>> heartbeat(@PathVariable long runId,
                                                    @RequestHeader(value = "X-Connector-Runner-Token", required = false) String runner,
                                                    @RequestHeader(value = "X-Connector-Callback-Token", required = false) String callback,
                                                    @RequestHeader(value = "X-Connector-Vendor-Id", required = false) String vendorHeader) {
        requireRunner(runner);
        long vendorId = requireVendor(vendorHeader);
        return ApiResult.ok(tenants.withVendor(vendorId,
                () -> service.heartbeat(runId, vendorId, callback)));
    }

    @PostMapping("/runs/{runId}/records")
    public ApiResult<Map<String, Object>> records(
            @PathVariable long runId,
            @RequestHeader(value = "X-Connector-Runner-Token", required = false) String runner,
            @RequestHeader(value = "X-Connector-Callback-Token", required = false) String callback,
            @RequestHeader(value = "X-Connector-Vendor-Id", required = false) String vendorHeader,
            @RequestBody ConnectorService.RecordsRequest request) {
        requireRunner(runner);
        long vendorId = requireVendor(vendorHeader);
        return ApiResult.ok(tenants.withVendor(vendorId,
                () -> service.ingestRecords(runId, vendorId, callback, request)));
    }

    @PostMapping("/runs/{runId}/finish")
    public ApiResult<Map<String, Object>> finish(
            @PathVariable long runId,
            @RequestHeader(value = "X-Connector-Runner-Token", required = false) String runner,
            @RequestHeader(value = "X-Connector-Callback-Token", required = false) String callback,
            @RequestHeader(value = "X-Connector-Vendor-Id", required = false) String vendorHeader,
            @RequestBody ConnectorService.FinishRequest request) {
        requireRunner(runner);
        long vendorId = requireVendor(vendorHeader);
        return ApiResult.ok(tenants.withVendor(vendorId,
                () -> service.finishRun(runId, vendorId, callback, request)));
    }

    private void requireRunner(String supplied) {
        if (runnerToken.isBlank() || supplied == null || supplied.isBlank()
                || !MessageDigest.isEqual(runnerToken.getBytes(StandardCharsets.UTF_8),
                supplied.getBytes(StandardCharsets.UTF_8))) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Connector runner is not authorized.");
        }
    }

    private static long requireVendor(String header) {
        if (header == null || header.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "X-Connector-Vendor-Id is required.");
        }
        try {
            return Long.parseLong(header.trim());
        } catch (NumberFormatException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "X-Connector-Vendor-Id is invalid.");
        }
    }
}
