package com.orithos.modules.webhook;

import com.orithos.common.ApiResult;
import com.orithos.common.BusinessException;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.AuthUser;
import com.orithos.security.CurrentUser;
import com.orithos.security.PermissionAccess;
import io.swagger.v3.oas.annotations.media.Schema;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/webhooks")
public class WebhookController {

    private static final Pattern EVENT_NAME = Pattern.compile("[A-Za-z0-9_.*-]{1,80}");
    private static final int MAX_EVENTS = 20;

    private final PosApiWebhookService webhooks;
    private final PermissionAccess permissions;

    public WebhookController(PosApiWebhookService webhooks, PermissionAccess permissions) {
        this.webhooks = webhooks;
        this.permissions = permissions;
    }

    @GetMapping
    public ApiResult<List<PosApiWebhookService.RegistrationView>> list() {
        Actor actor = requireActor();
        return ApiResult.ok(webhooks.list(actor.vendorId(), actor.tokenId()));
    }

    @PostMapping
    public ApiResult<Created> create(@RequestBody CreateRequest request) {
        Actor actor = requireActor();
        if (request == null || request.endpointUrl() == null || request.endpointUrl().isBlank()) {
            throw new BusinessException(40001, "Webhook endpoint URL is required.");
        }
        Set<String> events = normalizeEvents(request.events());
        String endpoint = request.endpointUrl().trim();
        try {
            PosApiWebhookService.Registration registration = webhooks.create(
                    actor.vendorId(), actor.tokenId() == null ? 0L : actor.tokenId(), endpoint, events);
            return ApiResult.ok(new Created(registration.id(), endpoint, registration.events(),
                    registration.secret()));
        } catch (IllegalArgumentException e) {
            throw new BusinessException(40001, "Invalid webhook endpoint: " + e.getMessage());
        } catch (IllegalStateException e) {
            throw new BusinessException(50300, "Webhook signing is not configured.");
        }
    }

    @DeleteMapping("/{id}")
    public ApiResult<Void> revoke(@PathVariable Long id) {
        Actor actor = requireActor();
        if (webhooks.revoke(actor.vendorId(), actor.tokenId(), id) == 0) {
            throw new BusinessException(40400, "Webhook not found.");
        }
        return ApiResult.ok();
    }

    @GetMapping("/{id}/deliveries")
    public ApiResult<List<PosApiWebhookService.DeliveryView>> deliveries(
            @PathVariable Long id,
            @RequestParam(defaultValue = "50") int limit) {
        Actor actor = requireActor();
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return ApiResult.ok(webhooks.deliveries(actor.vendorId(), actor.tokenId(), id, safeLimit));
    }

    @PostMapping("/{id}/test")
    public ApiResult<PosApiWebhookService.TestDelivery> test(@PathVariable Long id) {
        Actor actor = requireActor();
        return ApiResult.ok(webhooks.sendTest(actor.vendorId(), actor.tokenId(), id));
    }

    private Actor requireActor() {
        AuthUser user = CurrentUser.get();
        if (user == null) {
            throw new BusinessException(40100, "Unauthorized");
        }
        permissions.requirePermission("settings.integrations");
        Long vendorId = user.vendorId();
        if (vendorId == null) {
            throw new BusinessException(40100, "Authenticated vendor is required.");
        }
        return new Actor(vendorId, user.apiTokenId());
    }

    private static Set<String> normalizeEvents(Set<String> requested) {
        if (requested == null || requested.isEmpty()) {
            throw new BusinessException(40001, "At least one webhook event is required.");
        }
        LinkedHashSet<String> events = new LinkedHashSet<>();
        for (String raw : requested) {
            if (raw == null || raw.isBlank()) continue;
            String event = raw.trim();
            if (!EVENT_NAME.matcher(event).matches()) {
                throw new BusinessException(40001, "Invalid webhook event: " + raw);
            }
            events.add(event);
        }
        if (events.isEmpty()) {
            throw new BusinessException(40001, "At least one webhook event is required.");
        }
        if (events.size() > MAX_EVENTS) {
            throw new BusinessException(40001, "At most " + MAX_EVENTS + " webhook events are allowed.");
        }
        return Set.copyOf(events);
    }

    @Schema(name = "WebhookRegistrationRequest",
            description = "Request to register a signed outbound webhook.")
    public record CreateRequest(
            @Schema(description = "Public HTTPS endpoint that receives signed POST deliveries.",
                    example = "https://example.com/orithos/webhook")
            String endpointUrl,
            @Schema(description = "Event names to subscribe to; `*` subscribes to every event. Supported events "
                    + "include product.created, product.updated, product.deleted, inventory.adjusted, "
                    + "inventory.replaced, sale.completed, refund.completed, customer.created, customer.updated, "
                    + "customer.deleted, purchase.order.created, purchase.receipt.completed, and webhook.test.")
            Set<String> events) {
    }

    @Schema(name = "WebhookRegistrationCreated",
            description = "Newly created webhook registration. The signing secret is returned once.")
    public record Created(
            @Schema(description = "Webhook registration identifier.", example = "7")
            Long id,
            @Schema(description = "Registered HTTPS endpoint.", example = "https://example.com/orithos/webhook")
            String endpointUrl,
            @Schema(description = "Subscribed event names.")
            Set<String> events,
            @Schema(description = "Signing secret; returned only once at creation.",
                    example = "whsec_...")
            String secret) {
    }

    private record Actor(Long vendorId, Long tokenId) {
    }
}
