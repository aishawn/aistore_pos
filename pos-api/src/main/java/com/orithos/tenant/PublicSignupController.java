package com.orithos.tenant;

import com.orithos.common.ApiResult;
import com.orithos.modules.workspace.SignupIntent;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/public")
public class PublicSignupController {

    private final TenantProvisionService provisionService;
    private final SignupRateLimiter rateLimiter;
    private final TenantProperties tenantProperties;

    public PublicSignupController(TenantProvisionService provisionService,
                                  SignupRateLimiter rateLimiter,
                                  TenantProperties tenantProperties) {
        this.provisionService = provisionService;
        this.rateLimiter = rateLimiter;
        this.tenantProperties = tenantProperties;
    }

    public record SignupRequest(
            @Schema(description = "Organisation (tenant) display name.")
            @NotBlank String organisationName,
            @Schema(description = "Desired tenant subdomain.", example = "skr")
            @NotBlank String subdomain,
            @Schema(description = "Owner display name.")
            @NotBlank String ownerName,
            @Schema(description = "Owner login username.", example = "admin")
            @NotBlank String username,
            @Schema(description = "Owner email address.", example = "owner@example.com")
            @NotBlank String email,
            @Schema(description = "Initial owner password.")
            @NotBlank String password,
            @Schema(description = "Owner phone number.")
            String phone,
            @Schema(description = "Initial outlets to provision.")
            List<TenantProvisionService.OutletSpec> outlets,
            @Schema(description = "Whether to provision sample/dummy data.", example = "false")
            Boolean dummyData,
            @Schema(description = "Signup intent. AI creates an AI-only workspace with the existing POS as source of truth; omitted/POS keeps the existing full POS trial.", example = "AI")
            String intent
    ) {}

    @GetMapping("/subdomain-available")
    public ApiResult<Map<String, Object>> subdomainAvailable(@RequestParam String slug,
                                                             HttpServletRequest request) {
        rateLimiter.checkAvailable(clientIp(request));
        boolean available = provisionService.isSubdomainAvailable(slug);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("slug", slug == null ? null : slug.trim().toLowerCase());
        body.put("available", available);
        body.put("baseDomain", tenantProperties.getBaseDomain());
        body.put("previewHost", available && slug != null
                ? slug.trim().toLowerCase() + "." + tenantProperties.getBaseDomain()
                : null);
        return ApiResult.ok(body);
    }

    @PostMapping("/signup")
    public ApiResult<Map<String, Object>> signup(@Valid @RequestBody SignupRequest req,
                                                 HttpServletRequest request) {
        rateLimiter.checkSignup(clientIp(request));
        SignupIntent signupIntent = SignupIntent.parse(req.intent());
        TenantProvisionService.ProvisionResult result = provisionService.provision(
                new TenantProvisionService.ProvisionRequest(
                        req.organisationName(),
                        req.subdomain(),
                        req.ownerName(),
                        req.username(),
                        req.email(),
                        req.password(),
                        req.phone(),
                        null,
                        req.outlets(),
                        req.dummyData(),
                        signupIntent));
        boolean seedDummy = !signupIntent.isAiOnly() && Boolean.TRUE.equals(req.dummyData());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("vendorId", result.vendorId());
        body.put("subdomain", result.subdomain());
        body.put("redirectHost", result.redirectHost());
        body.put("bootstrapToken", result.bootstrapToken());
        body.put("outletId", result.outletId());
        body.put("userId", result.userId());
        body.put("dummyData", seedDummy);
        body.put("outletCount", req.outlets() == null || req.outlets().isEmpty() ? 1 : req.outlets().size());
        body.put("workspaceMode", result.workspaceMode());
        return ApiResult.ok(body);
    }

    private static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }
}
