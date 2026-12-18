package com.orithos.config;

import com.orithos.modules.apikey.ApiScopeCatalog;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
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
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Makes the runtime-generated OpenAPI document describe the API that actually runs. */
@Configuration
public class OpenApiConfig {
    private static final String BEARER_SCHEME = "bearerAuth";
    private static final Set<String> GENERIC_SUMMARIES = Set.of("List", "Get", "Create", "Update", "Delete");

    @Bean
    public OpenAPI orithosOpenAPI() {
        return new OpenAPI()
                .info(apiInfo())
                .servers(List.of(currentStoreServer()))
                .components(new Components().addSecuritySchemes(BEARER_SCHEME, bearerScheme()))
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
            openApi.setTags(ApiDocumentation.swaggerTags());
            markPublicOperations(openApi);
            annotateApiTokenScopes(openApi);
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
        return new SecurityScheme()
                .type(SecurityScheme.Type.HTTP)
                .scheme("bearer")
                .bearerFormat("JWT or orithos_sk_ API token")
                .description("Store user access token from POST /api/auth/token, or a scoped token "
                        + "created at POST /api/api-tokens (orithos_sk_...).");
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
                } else if (ApiScopeCatalog.isSessionOnlyPath(probePath)) {
                    operation.addExtension("x-api-token-access", "session-only");
                } else {
                    ApiScopeCatalog.moduleForPath(probePath).ifPresentOrElse(
                            module -> operation.addExtension("x-api-token-scope",
                                    ApiScopeCatalog.scopeName(module,
                                            ApiScopeCatalog.isWriteMethod(method.name()))),
                            () -> operation.addExtension("x-api-token-access", "unavailable"));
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
