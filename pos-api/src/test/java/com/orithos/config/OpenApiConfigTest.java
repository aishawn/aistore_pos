package com.orithos.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import org.junit.jupiter.api.Test;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.bind.annotation.RequestMapping;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiConfigTest {

    @Test
    void generatedDocumentDescribesTheNativeApiAndDropsRetiredOperations() {
        OpenAPI openApi = new OpenAPI();
        Components components = new Components();
        Schema<?> exampleModel = new ObjectSchema();
        exampleModel.addProperty("name", new StringSchema());
        exampleModel.addProperty("status", new StringSchema());
        exampleModel.addProperty("documented", new StringSchema().description("Existing description."));
        components.addSchemas("ExampleModel", exampleModel);
        openApi.setComponents(components);
        Paths paths = new Paths();
        paths.addPathItem("/api/webhooks",
                new PathItem().get(new Operation()).post(new Operation()));
        paths.addPathItem("/api/webhooks/{id}",
                new PathItem().delete(new Operation()).put(new Operation()));
        paths.addPathItem("/api/webhooks/{id}/deliveries", new PathItem().get(new Operation()));
        paths.addPathItem("/api/webhooks/{id}/test", new PathItem().post(new Operation()));
        paths.addPathItem("/api/stocktakes", new PathItem().get(new Operation()));
        paths.addPathItem("/api/customers/export", new PathItem().get(new Operation()));
        paths.addPathItem("/api/customers/statements/preview", new PathItem().get(new Operation()));
        paths.addPathItem("/api/products", new PathItem().get(new Operation()));
        paths.addPathItem("/api/sales", new PathItem().post(new Operation()));
        paths.addPathItem("/api/sales/checkout", new PathItem().post(new Operation()));
        paths.addPathItem("/api/sales/{saleId}/refunds", new PathItem().post(new Operation()));
        paths.addPathItem("/api/auth/token", new PathItem().post(new Operation()));
        paths.addPathItem("/api/auth/me", new PathItem().get(new Operation()));
        paths.addPathItem("/api/auth/work-context", new PathItem().post(new Operation()));
        paths.addPathItem("/api/users", new PathItem().get(new Operation()).post(new Operation()));
        paths.addPathItem("/api/users/{id}", new PathItem().get(new Operation()).delete(new Operation()));
        paths.addPathItem("/api/public/version", new PathItem().get(new Operation()));
        paths.addPathItem("/api/auth/token/logout", new PathItem().post(new Operation()));
        paths.addPathItem("/api/integrations/shopfront/snapshot", new PathItem().get(new Operation()));
        paths.addPathItem("/api/integrations/shopfront/products:split-aliases",
                new PathItem().post(new Operation()));
        paths.addPathItem("/api/tenant/sample-data/purge", new PathItem().post(new Operation()));
        paths.addPathItem("/api/registers/{registerId}",
                new PathItem()
                        .get(new Operation())
                        .patch(new Operation()));
        paths.addPathItem("/api/stock-list", new PathItem().get(new Operation()));
        paths.addPathItem("/api/stock-list/{id}", new PathItem().patch(new Operation()));
        paths.addPathItem("/api/stocktakes/express", new PathItem().post(new Operation()));
        paths.addPathItem("/api/stocktakes/{id}/express", new PathItem().get(new Operation()));
        paths.addPathItem("/api/stocktakes/{id}/product-search", new PathItem().get(new Operation()));
        paths.addPathItem("/api/stocktakes/{id}/scan", new PathItem().post(new Operation()));
        paths.addPathItem("/api/external-stocktakes", new PathItem().get(new Operation()));
        paths.addPathItem("/api/promotions",
                new PathItem().get(new Operation()).post(new Operation()));
        paths.addPathItem("/api/promotions/{id}", new PathItem().get(new Operation()));
        paths.addPathItem("/api/gift-cards",
                new PathItem().get(new Operation()).post(new Operation()));
        paths.addPathItem("/api/gift-cards/{id}",
                new PathItem().get(new Operation()).put(new Operation()));
        paths.addPathItem("/api/gift-cards/movements", new PathItem().get(new Operation()));
        paths.addPathItem("/api/gift-cards/export", new PathItem().get(new Operation()));
        paths.addPathItem("/api/gift-cards/import-template", new PathItem().get(new Operation()));
        openApi.setPaths(paths);

        OpenApiCustomizer customizer = new OpenApiConfig().orithosOpenApiCustomizer(true);
        customizer.customise(openApi);

        assertTrue(openApi.getPaths().containsKey("/api/webhooks"));
        assertTrue(openApi.getPaths().containsKey("/api/webhooks/{id}"));
        assertTrue(openApi.getPaths().containsKey("/api/webhooks/{id}/deliveries"));
        assertTrue(openApi.getPaths().containsKey("/api/webhooks/{id}/test"));
        assertNull(openApi.getPaths().get("/api/webhooks/{id}").getPut());
        assertFalse(openApi.getPaths().containsKey("/api/stocktakes"));
        assertFalse(openApi.getPaths().containsKey("/api/external-stocktakes"));
        assertTrue(openApi.getPaths().containsKey("/api/customers/export"));
        assertNull(openApi.getPaths().get("/api/customers/export").getPost());
        assertTrue(openApi.getPaths().containsKey("/api/customers/statements/preview"));
        assertFalse(openApi.getPaths().containsKey("/api/sales"));
        assertTrue(openApi.getPaths().containsKey("/api/products"));
        assertTrue(openApi.getPaths().containsKey("/api/sales/checkout"));
        assertTrue(openApi.getPaths().containsKey("/api/sales/{saleId}/refunds"));
        assertTrue(openApi.getPaths().containsKey("/api/stock-list"));
        assertTrue(openApi.getPaths().containsKey("/api/stock-list/{id}"));
        assertTrue(openApi.getPaths().containsKey("/api/stocktakes/express"));
        assertTrue(openApi.getPaths().containsKey("/api/stocktakes/{id}/express"));
        assertTrue(openApi.getPaths().containsKey("/api/stocktakes/{id}/product-search"));
        assertTrue(openApi.getPaths().containsKey("/api/stocktakes/{id}/scan"));
        assertTrue(openApi.getPaths().containsKey("/api/promotions"));
        assertTrue(openApi.getPaths().containsKey("/api/promotions/{id}"));
        assertNull(openApi.getPaths().get("/api/promotions").getPost());
        assertTrue(openApi.getPaths().containsKey("/api/gift-cards"));
        assertTrue(openApi.getPaths().containsKey("/api/gift-cards/{id}"));
        assertTrue(openApi.getPaths().containsKey("/api/gift-cards/movements"));
        assertTrue(openApi.getPaths().containsKey("/api/gift-cards/export"));
        assertTrue(openApi.getPaths().containsKey("/api/gift-cards/import-template"));
        assertNull(openApi.getPaths().get("/api/gift-cards/export").getPost());
        assertNull(openApi.getPaths().get("/api/gift-cards").getPost());
        assertNull(openApi.getPaths().get("/api/gift-cards/{id}").getPut());
        assertFalse(openApi.getPaths().containsKey("/api/integrations/shopfront/snapshot"));
        assertFalse(openApi.getPaths().containsKey("/api/integrations/shopfront/products:split-aliases"));
        assertFalse(openApi.getPaths().containsKey("/api/tenant/sample-data/purge"));

        PathItem register = openApi.getPaths().get("/api/registers/{registerId}");
        assertNotNull(register.getGet());
        assertNull(register.getPatch());

        assertEquals(ApiDocumentation.TITLE, openApi.getInfo().getTitle());
        assertEquals(ApiDocumentation.VERSION, openApi.getInfo().getVersion());
        assertEquals("/", openApi.getServers().getFirst().getUrl());
        assertNotNull(openApi.getComponents().getSecuritySchemes().get("bearerAuth"));
        assertNotNull(openApi.getSecurity());
        assertTrue(openApi.getSecurity().stream()
                .anyMatch(requirement -> requirement.containsKey("bearerAuth")));
        assertNotNull(openApi.getComponents().getSecuritySchemes().get("apiTokenAuth"));
        assertTrue(openApi.getPaths().get("/api/auth/token").getPost().getSecurity().isEmpty());
        assertTrue(openApi.getPaths().get("/api/public/version").getGet().getSecurity().isEmpty());
        assertEquals(java.util.List.of("bearerAuth"),
                securitySchemeNames(openApi.getPaths().get("/api/auth/token/logout").getPost()));
        assertEquals(java.util.List.of("bearerAuth"),
                securitySchemeNames(openApi.getPaths().get("/api/auth/work-context").getPost()));
        assertEquals(java.util.List.of("apiTokenAuth", "bearerAuth"),
                securitySchemeNames(openApi.getPaths().get("/api/products").getGet()));
        assertEquals("identity:write", openApi.getPaths().get("/api/users").getPost()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("identity:read", openApi.getPaths().get("/api/users").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("identity:read", openApi.getPaths().get("/api/auth/me").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("identity:write", openApi.getPaths().get("/api/users/{id}").getDelete()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("session-only", openApi.getPaths().get("/api/auth/work-context").getPost()
                .getExtensions().get("x-api-token-access"));
        assertEquals(java.util.List.of("apiTokenAuth", "bearerAuth"),
                securitySchemeNames(openApi.getPaths().get("/api/users").getPost()));
        assertEquals(java.util.List.of("apiTokenAuth", "bearerAuth"),
                securitySchemeNames(openApi.getPaths().get("/api/auth/me").getGet()));
        assertEquals("catalog:read", openApi.getPaths().get("/api/products").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("sales:write", openApi.getPaths().get("/api/sales/checkout").getPost()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("public", openApi.getPaths().get("/api/public/version").getGet()
                .getExtensions().get("x-api-token-access"));
        assertEquals("session-only", openApi.getPaths().get("/api/auth/token/logout").getPost()
                .getExtensions().get("x-api-token-access"));
        assertEquals("inventory:read", openApi.getPaths().get("/api/stock-list").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("inventory:write", openApi.getPaths().get("/api/stock-list/{id}").getPatch()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("inventory:write", openApi.getPaths().get("/api/stocktakes/express").getPost()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("inventory:read", openApi.getPaths().get("/api/stocktakes/{id}/express").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("inventory:write", openApi.getPaths().get("/api/stocktakes/{id}/scan").getPost()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("pricing:read", openApi.getPaths().get("/api/promotions").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("pricing:read", openApi.getPaths().get("/api/promotions/{id}").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("customers:read", openApi.getPaths().get("/api/gift-cards").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("customers:read", openApi.getPaths().get("/api/gift-cards/{id}").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("customers:read", openApi.getPaths().get("/api/gift-cards/movements").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("integrations:read", openApi.getPaths().get("/api/webhooks").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("integrations:write", openApi.getPaths().get("/api/webhooks").getPost()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("integrations:write", openApi.getPaths().get("/api/webhooks/{id}").getDelete()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("integrations:read", openApi.getPaths().get("/api/webhooks/{id}/deliveries").getGet()
                .getExtensions().get("x-api-token-scope"));
        assertEquals("integrations:write", openApi.getPaths().get("/api/webhooks/{id}/test").getPost()
                .getExtensions().get("x-api-token-scope"));
        assertNotNull(openApi.getComponents().getSchemas().get("ApiError"));
        Schema<?> apiError = openApi.getComponents().getSchemas().get("ApiError");
        assertNotNull(((Schema<?>) apiError.getProperties().get("code")).getDescription());
        assertNotNull(((Schema<?>) apiError.getProperties().get("message")).getExample());
        assertTrue(openApi.getComponents().getResponses().containsKey("TooManyRequests"));
        assertNotNull(openApi.getComponents().getResponses().get("TooManyRequests")
                .getHeaders().get("Retry-After"));

        Schema<?> exampleSchema = openApi.getComponents().getSchemas().get("ExampleModel");
        assertEquals("Display name.",
                ((Schema<?>) exampleSchema.getProperties().get("name")).getDescription());
        assertEquals("Existing description.",
                ((Schema<?>) exampleSchema.getProperties().get("documented")).getDescription());

        assertTrue(openApi.getPaths().get("/api/products").getGet().getResponses()
                .containsKey("default"));
        assertTrue(openApi.getPaths().get("/api/products").getGet().getResponses()
                .containsKey("401"));
        assertTrue(openApi.getPaths().get("/api/products").getGet().getResponses()
                .containsKey("403"));
        assertTrue(openApi.getPaths().get("/api/sales/checkout").getPost().getResponses()
                .containsKey("429"));
        assertTrue(openApi.getPaths().get("/api/public/version").getGet().getResponses()
                .containsKey("default"));
        assertFalse(openApi.getPaths().get("/api/public/version").getGet().getResponses()
                .containsKey("401"));
        assertFalse(openApi.getPaths().get("/api/public/version").getGet().getResponses()
                .containsKey("429"));
        assertEquals(ApiDocumentation.TAGS.size(), openApi.getTags().size());
    }

    /** Flattens each alternative security requirement into the scheme name it uses. */
    private static java.util.List<String> securitySchemeNames(Operation operation) {
        return operation.getSecurity().stream()
                .flatMap(requirement -> requirement.keySet().stream())
                .toList();
    }

    @Test
    void legacyOperationsRemainDocumentedWhenTheNativeOnlyGateIsOff() {
        OpenAPI openApi = new OpenAPI();
        openApi.setPaths(new Paths().addPathItem("/api/gift-cards/export",
                new PathItem().get(new Operation())));

        new OpenApiConfig().orithosOpenApiCustomizer(false).customise(openApi);

        assertTrue(openApi.getPaths().containsKey("/api/gift-cards/export"));
    }

    @Test
    void operationCustomizerUsesTheCuratedTagAndAReadableSummary() throws Exception {
        HandlerMethod handler = new HandlerMethod(
                new StocktakeController(),
                StocktakeController.class.getMethod("list"));
        Operation operation = new Operation();

        new OpenApiConfig().orithosOperationCustomizer().customize(operation, handler);

        assertEquals(java.util.List.of("Catalog & inventory"), operation.getTags());
        assertEquals("List stocktakes", operation.getSummary());
    }

    @Test
    void unrelatedControllerFallsBackToItsOwnName() {
        ApiDocumentation.ApiTag tag = ApiDocumentation.tagFor(UnmappedController.class);

        assertEquals("Unmapped", tag.name());
        assertNull(tag.description());
    }

    @RequestMapping("/api/stocktakes")
    static class StocktakeController {
        public void list() {
        }
    }

    static class UnmappedController {
    }
}
