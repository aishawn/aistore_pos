package com.orithos.config;

import com.orithos.modules.apikey.ApiScopeCatalog;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.method.HandlerMethod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Makes the runtime-generated OpenAPI document describe the API that actually runs. */
@Configuration
public class OpenApiConfig {
    private static final String BEARER_SCHEME = "bearerAuth";
    private static final String API_TOKEN_SCHEME = "apiTokenAuth";
    private static final Set<String> GENERIC_SUMMARIES = Set.of("List", "Get", "Create", "Update", "Delete");
    private static final Map<String, String> COMMON_FIELD_DESCRIPTIONS = Map.ofEntries(
            Map.entry("id", "Primary identifier."),
            Map.entry("name", "Display name."),
            Map.entry("status", "Lifecycle or processing status."),
            Map.entry("type", "Resource or record type."),
            Map.entry("description", "Optional description."),
            Map.entry("code", "External or user-facing code."),
            Map.entry("message", "Human-readable message."),
            Map.entry("vendorId", "Vendor (tenant) identifier."),
            Map.entry("outletId", "Outlet identifier."),
            Map.entry("createdAt", "Creation timestamp."),
            Map.entry("updatedAt", "Last update timestamp."),
            Map.entry("deletedAt", "Soft-deletion timestamp; null when active."),
            Map.entry("expiresAt", "Expiration timestamp; null when the record does not expire."),
            Map.entry("revokedAt", "Revocation timestamp; null while active."),
            Map.entry("lastUsedAt", "Last authenticated use timestamp."),
            Map.entry("active", "Whether this record is active."),
            Map.entry("quantity", "Quantity."),
            Map.entry("price", "Selling price."),
            Map.entry("cost", "Unit cost."),
            Map.entry("total", "Total value or count."),
            Map.entry("page", "One-based page number."),
            Map.entry("size", "Maximum number of items per page."),
            Map.entry("items", "Items in this page."),
            Map.entry("data", "Operation payload or error data."),
            Map.entry("sale", "Related sale."),
            Map.entry("tokenPrefix", "Public prefix used to identify the token."),
            Map.entry("token", "Raw API token; returned only once at creation."),
            Map.entry("ownerUsername", "User who created the token."),
            Map.entry("scopes", "Granted module scopes."),
            Map.entry("rateLimitPerMinute", "Per-minute request limit."),
            Map.entry("dailyQuota", "Daily request quota."),
            Map.entry("endpointUrl", "HTTPS endpoint that receives deliveries."),
            Map.entry("events", "Subscribed webhook event names."),
            Map.entry("secret", "Webhook signing secret; returned only once at creation."),
            Map.entry("attempts", "Delivery attempts made."),
            Map.entry("eventId", "Unique event identifier used for deduplication."),
            Map.entry("eventType", "Event name."),
            Map.entry("nextAttemptAt", "Next scheduled delivery attempt."),
            Map.entry("deliveredAt", "Successful delivery timestamp."));

    @Bean
    public OpenAPI orithosOpenAPI() {
        return new OpenAPI()
                .info(apiInfo())
                .servers(List.of(currentStoreServer()))
                .components(new Components()
                        .addSecuritySchemes(BEARER_SCHEME, bearerScheme())
                        .addSecuritySchemes(API_TOKEN_SCHEME, apiTokenScheme()))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_SCHEME))
                .tags(ApiDocumentation.swaggerTags());
    }

    /** Replaces controller-class tags and bare method names with readable documentation labels. */
    @Bean
    public OperationCustomizer orithosOperationCustomizer() {
        return (operation, handlerMethod) -> {
            ApiDocumentation.ApiTag tag = ApiDocumentation.tagFor(handlerMethod.getBeanType());
            operation.setTags(List.of(tag.name()));
            if (operation.getSummary() == null || operation.getSummary().isBlank()) {
                String summary = summaryFor(handlerMethod);
                if (!summary.isBlank()) {
                    operation.setSummary(summary);
                }
            }
            return operation;
        };
    }

    /**
     * Removes routes that the runtime gate answers with HTTP 410 so the document does not
     * advertise retired Classic endpoints as callable API operations.
     */
    @Bean
    public OpenApiCustomizer orithosOpenApiCustomizer(
            @Value("${app.native-pos-only-mode:true}") boolean nativePosOnlyMode) {
        return openApi -> {
            if (nativePosOnlyMode) {
                removeRetiredOperations(openApi);
            }
            openApi.setInfo(apiInfo());
            openApi.setServers(List.of(currentStoreServer()));
            openApi.setSecurity(List.of(new SecurityRequirement().addList(BEARER_SCHEME)));
            if (openApi.getComponents() == null) {
                openApi.setComponents(new Components());
            }
            openApi.getComponents().addSecuritySchemes(BEARER_SCHEME, bearerScheme());
            openApi.getComponents().addSecuritySchemes(API_TOKEN_SCHEME, apiTokenScheme());
            openApi.setTags(ApiDocumentation.swaggerTags());
            markPublicOperations(openApi);
            annotateApiTokenScopes(openApi);
            addErrorResponses(openApi);
            enrichSchemas(openApi);
        };
    }

    /** Operations outside the Bearer-protected surface carry an explicit empty security list. */
    private static void markPublicOperations(OpenAPI openApi) {
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().forEach((path, item) -> {
            if (item == null || !PublicApiRoutes.isPublic(path)) {
                return;
            }
            item.readOperations().forEach(operation -> operation.setSecurity(List.of()));
        });
    }

    private static String summaryFor(HandlerMethod handlerMethod) {
        String base = ApiDocumentation.humanize(handlerMethod.getMethod().getName());
        if (base.isBlank() || !GENERIC_SUMMARIES.contains(base)) {
            return base;
        }
        String resource = resourceFor(handlerMethod.getBeanType());
        return resource.isBlank() ? base : base + " " + resource;
    }

    private static String resourceFor(Class<?> controllerType) {
        RequestMapping mapping = controllerType.getAnnotation(RequestMapping.class);
        String path = "";
        if (mapping != null) {
            String[] values = mapping.value().length > 0 ? mapping.value() : mapping.path();
            if (values.length > 0) {
                path = values[0];
            }
        }
        path = path.replaceFirst("^/api(?:/|$)", "");
        int slash = path.indexOf('/');
        if (slash >= 0) {
            path = path.substring(0, slash);
        }
        path = path.replace('{', ' ').replace('}', ' ')
                .replace(':', ' ').replace('-', ' ').replace('_', ' ').trim();
        if (path.isBlank()) {
            path = controllerType.getSimpleName().replaceFirst("Controller$", "");
        }
        return path.isBlank() ? "" : path.toLowerCase(Locale.ROOT);
    }

    private static Info apiInfo() {
        return new Info()
                .title(ApiDocumentation.TITLE)
                .version(ApiDocumentation.VERSION)
                .description(ApiDocumentation.DESCRIPTION);
    }

    private static Server currentStoreServer() {
        return new Server().url("/").description("Current Orithos store host");
    }

    private static SecurityScheme bearerScheme() {
        SecurityScheme scheme = new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT store-user access token")
                .description("Short-lived store-user session token. Sign in as an existing store user with "
                        + "POST /api/auth/token (store host) to receive data.accessToken, or exchange a "
                        + "sign-up bootstrap token with POST /api/auth/bootstrap. Send it as "
                        + "`Authorization: Bearer <accessToken>`. Session-only operations (platform and "
                        + "tenant administration, API token management, and the sign-in lifecycle routes "
                        + "POST /api/auth/work-context, /api/auth/change-password and /api/auth/logout) "
                        + "accept only this credential. A session token keeps the signed-in user's store "
                        + "role permissions.");
        scheme.addExtension("x-scalar-secret-token", "<store-user accessToken from POST /api/auth/token>");
        return scheme;
    }

    private static SecurityScheme apiTokenScheme() {
        SecurityScheme scheme = new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("orithos_sk_... scoped store API token")
                .description("Long-lived scoped store API token. Create it while signed in at "
                        + "Settings → Account → Developer & API or with POST /api/api-tokens; the raw "
                        + "`orithos_sk_...` value is shown once. Send it as "
                        + "`Authorization: Bearer orithos_sk_...`. Every operation that accepts an API "
                        + "token publishes its required module scope as `x-api-token-scope`; write "
                        + "includes read. Inside a granted module the token acts with store-administrator "
                        + "authority. It cannot call session-only operations (HTTP 403, code 40302).")
                ;
        scheme.addExtension("x-scalar-secret-token",
                "<orithos_sk_... from Settings → Account → Developer & API>");
        return scheme;
    }

    /**
     * Publishes the module scope a long-lived API token needs for each operation.
     * The runtime filter enforces the same mapping; an unknown path is denied.
     */
    private static void annotateApiTokenScopes(OpenAPI openApi) {
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().forEach((path, item) -> {
            if (item == null) {
                return;
            }
            String probePath = path.replaceAll("\\{[^}]+}", "1");
            item.readOperationsMap().forEach((method, operation) -> {
                if (PublicApiRoutes.isPublic(probePath)) {
                    operation.addExtension("x-api-token-access", "public");
                    operation.setSecurity(List.of());
                } else if (ApiScopeCatalog.isSessionOnlyPath(probePath)) {
                    operation.addExtension("x-api-token-access", "session-only");
                    operation.setSecurity(sessionOnlySecurity());
                } else {
                    ApiScopeCatalog.moduleForPath(probePath).ifPresentOrElse(
                            module -> {
                                operation.addExtension("x-api-token-scope",
                                        ApiScopeCatalog.scopeName(module,
                                                ApiScopeCatalog.isWriteMethod(method.name())));
                                operation.setSecurity(apiTokenOrSessionSecurity());
                            },
                            () -> {
                                operation.addExtension("x-api-token-access", "unavailable");
                                operation.setSecurity(sessionOnlySecurity());
                            });
                }
            });
        });
    }

    /** Platform/token/sign-in lifecycle operations: a signed-in store user only. */
    private static List<SecurityRequirement> sessionOnlySecurity() {
        return List.of(new SecurityRequirement().addList(BEARER_SCHEME));
    }

    /**
     * Module-scoped operations accept either credential. The API token scheme is
     * listed first so generated code samples show the primary integration credential.
     */
    private static List<SecurityRequirement> apiTokenOrSessionSecurity() {
        return List.of(new SecurityRequirement().addList(API_TOKEN_SCHEME),
                new SecurityRequirement().addList(BEARER_SCHEME));
    }

    /** Documents the uniform error envelope and attaches the applicable error responses to each operation. */
    private static void addErrorResponses(OpenAPI openApi) {
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        Components components = openApi.getComponents();
        if (components.getSchemas() == null || !components.getSchemas().containsKey("ApiError")) {
            components.addSchemas("ApiError", apiErrorSchema());
        }
        components.addResponses("DefaultError",
                errorResponse("Error envelope; `code` identifies the failure and `message` is safe to display."));
        components.addResponses("BadRequest", errorResponse("Malformed or invalid request (400xx)."));
        components.addResponses("Unauthorized", errorResponse("Missing, invalid, or expired credentials (401xx)."));
        components.addResponses("Forbidden", errorResponse("Authenticated but not permitted (403xx)."));
        components.addResponses("NotFound", errorResponse("Resource not found (404xx)."));
        components.addResponses("Conflict", errorResponse("Request conflicts with current state (409xx)."));
        components.addResponses("TooManyRequests", rateLimitResponse());
        components.addResponses("InternalError", errorResponse("Unexpected server failure (500xx/503xx)."));
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().forEach((path, item) -> {
            if (item == null) {
                return;
            }
            String probePath = path.replaceAll("\\{[^}]+}", "1");
            boolean publicRoute = PublicApiRoutes.isPublic(probePath);
            item.readOperationsMap().forEach((method, operation) -> {
                ApiResponses responses = operation.getResponses();
                if (responses == null) {
                    responses = new ApiResponses();
                    operation.setResponses(responses);
                }
                responses.putIfAbsent("default", responseRef("DefaultError"));
                if (!publicRoute) {
                    responses.putIfAbsent("401", responseRef("Unauthorized"));
                    responses.putIfAbsent("403", responseRef("Forbidden"));
                }
                if (operation.getExtensions() != null
                        && operation.getExtensions().containsKey("x-api-token-scope")) {
                    responses.putIfAbsent("429", responseRef("TooManyRequests"));
                }
            });
        });
    }

    private static Schema<?> apiErrorSchema() {
        Schema<?> schema = new ObjectSchema();
        schema.setDescription("Uniform Orithos error envelope. Business failures may return HTTP 200 "
                + "with a non-zero code, so callers must check both the HTTP status and `code`.");
        schema.addProperty("code", new IntegerSchema()
                .description("Numeric Orithos error code; 0 means success.")
                .example(40301));
        schema.addProperty("message", new StringSchema()
                .description("Human-readable error message.")
                .example("You do not have permission for this action"));
        schema.addProperty("data", new ObjectSchema()
                .nullable(true)
                .description("Error payload; null for failures."));
        schema.setRequired(List.of("code", "message"));
        return schema;
    }

    private static ApiResponse errorResponse(String description) {
        return new ApiResponse()
                .description(description)
                .content(new Content().addMediaType(
                        org.springframework.http.MediaType.APPLICATION_JSON_VALUE,
                        new MediaType().schema(new Schema<>().$ref("#/components/schemas/ApiError"))));
    }

    private static ApiResponse rateLimitResponse() {
        ApiResponse response = errorResponse("Rate limit or daily quota exceeded (429xx).");
        Map<String, Header> headers = new LinkedHashMap<>();
        headers.put("Retry-After", header("Seconds until the next request is allowed."));
        headers.put("X-RateLimit-Limit", header("Per-minute request limit for the API token."));
        headers.put("X-RateLimit-Remaining", header("Requests remaining in the current minute."));
        headers.put("X-Daily-Quota-Limit", header("Daily request quota for the API token."));
        headers.put("X-Daily-Quota-Remaining", header("Requests remaining in the current daily quota."));
        response.setHeaders(headers);
        return response;
    }

    private static Header header(String description) {
        return new Header().description(description).schema(new StringSchema().example("60"));
    }

    private static ApiResponse responseRef(String name) {
        return new ApiResponse().$ref("#/components/responses/" + name);
    }

    /** Adds safe, non-destructive field descriptions and examples where the DTOs do not already document them. */
    private static void enrichSchemas(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        openApi.getComponents().getSchemas().forEach((name, schema) -> {
            if (schema == null || schema.getProperties() == null) {
                return;
            }
            schema.getProperties().forEach((propertyName, rawProperty) -> {
                if (!(rawProperty instanceof Schema<?> property)) {
                    return;
                }
                if (property.getDescription() == null || property.getDescription().isBlank()) {
                    String description = COMMON_FIELD_DESCRIPTIONS.get(propertyName);
                    if (description != null) {
                        property.setDescription(description);
                    }
                }
            });
        });
    }

    private static void removeRetiredOperations(OpenAPI openApi) {
        if (openApi.getPaths() == null) {
            return;
        }
        var entries = openApi.getPaths().entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            PathItem item = entry.getValue();
            if (item == null) {
                continue;
            }
            // The gate matches numeric ids. The OpenAPI path templates use ids for the
            // routes whose retirement depends on the concrete path.
            String probePath = entry.getKey().replaceAll("\\{[^}]+}", "1");
            var operations = new ArrayList<>(item.readOperationsMap().entrySet());
            for (var operation : operations) {
                if (LegacyApiPolicy.isRetired(probePath, operation.getKey().name())) {
                    clearOperation(item, operation.getKey());
                }
            }
            if (item.readOperationsMap().isEmpty()) {
                entries.remove();
            }
        }
    }

    private static void clearOperation(PathItem item, PathItem.HttpMethod method) {
        switch (method) {
            case GET -> item.setGet(null);
            case PUT -> item.setPut(null);
            case POST -> item.setPost(null);
            case DELETE -> item.setDelete(null);
            case PATCH -> item.setPatch(null);
            case HEAD -> item.setHead(null);
            case OPTIONS -> item.setOptions(null);
            case TRACE -> item.setTrace(null);
            default -> {
            }
        }
    }
}
