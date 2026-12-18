package com.orithos.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import org.junit.jupiter.api.Test;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.web.method.HandlerMethod;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiConfigTest {

    @Test
    void generatedDocumentDescribesTheNativeApiAndDropsRetiredOperations() {
        OpenAPI openApi = new OpenAPI();
        Paths paths = new Paths();
        paths.addPathItem("/api/webhooks", new PathItem().get(new Operation()));
        paths.addPathItem("/api/stocktakes", new PathItem().get(new Operation()));
        paths.addPathItem("/api/customers/export", new PathItem().get(new Operation()));
        paths.addPathItem("/api/products", new PathItem().get(new Operation()));
        paths.addPathItem("/api/sales", new PathItem().post(new Operation()));
        paths.addPathItem("/api/sales/checkout", new PathItem().post(new Operation()));
        paths.addPathItem("/api/sales/{saleId}/refunds", new PathItem().post(new Operation()));
        paths.addPathItem("/api/registers/{registerId}",
                new PathItem()
                        .get(new Operation())
                        .patch(new Operation()));
        openApi.setPaths(paths);

        OpenApiCustomizer customizer = new OpenApiConfig().orithosOpenApiCustomizer(true);
        customizer.customise(openApi);

        assertFalse(openApi.getPaths().containsKey("/api/webhooks"));
        assertFalse(openApi.getPaths().containsKey("/api/stocktakes"));
        assertFalse(openApi.getPaths().containsKey("/api/customers/export"));
        assertFalse(openApi.getPaths().containsKey("/api/sales"));
        assertTrue(openApi.getPaths().containsKey("/api/products"));
        assertTrue(openApi.getPaths().containsKey("/api/sales/checkout"));
        assertTrue(openApi.getPaths().containsKey("/api/sales/{saleId}/refunds"));

        PathItem register = openApi.getPaths().get("/api/registers/{registerId}");
        assertNotNull(register.getGet());
        assertNull(register.getPatch());

        assertEquals(ApiDocumentation.TITLE, openApi.getInfo().getTitle());
        assertEquals(ApiDocumentation.VERSION, openApi.getInfo().getVersion());
        assertEquals("/", openApi.getServers().getFirst().getUrl());
        assertNotNull(openApi.getComponents().getSecuritySchemes().get("bearerAuth"));
        assertEquals(ApiDocumentation.TAGS.size(), openApi.getTags().size());
    }

    @Test
    void legacyOperationsRemainDocumentedWhenTheNativeOnlyGateIsOff() {
        OpenAPI openApi = new OpenAPI();
        openApi.setPaths(new Paths().addPathItem("/api/webhooks", new PathItem().get(new Operation())));

        new OpenApiConfig().orithosOpenApiCustomizer(false).customise(openApi);

        assertTrue(openApi.getPaths().containsKey("/api/webhooks"));
    }

    @Test
    void operationCustomizerUsesTheCuratedTagAndAReadableSummary() throws Exception {
        HandlerMethod handler = new HandlerMethod(
                new StocktakeController(),
                StocktakeController.class.getMethod("list"));
        Operation operation = new Operation();

        new OpenApiConfig().orithosOperationCustomizer().customize(operation, handler);

        assertEquals(java.util.List.of("Catalog & inventory"), operation.getTags());
        assertEquals("List", operation.getSummary());
    }

    @Test
    void unrelatedControllerFallsBackToItsOwnName() {
        ApiDocumentation.ApiTag tag = ApiDocumentation.tagFor(UnmappedController.class);

        assertEquals("Unmapped", tag.name());
        assertNull(tag.description());
    }

    static class StocktakeController {
        public void list() {
        }
    }

    static class UnmappedController {
    }
}
