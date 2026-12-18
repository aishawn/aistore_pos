package com.orithos.config;

import com.orithos.modules.apikey.ApiScopeCatalog;
import com.orithos.modules.apikey.ApiTokenAuditEntry;
import com.orithos.modules.apikey.ApiTokenController;
import com.orithos.modules.apikey.ApiTokenService;
import com.orithos.modules.apikey.ApiTokenView;
import com.orithos.modules.giftcard.GiftCard;
import com.orithos.modules.giftcard.GiftCardMovement;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.ProductBarcode;
import com.orithos.modules.product.ProductInventory;
import com.orithos.modules.product.ProductPrice;
import com.orithos.modules.promotion.Promotion;
import com.orithos.modules.promotion.PromotionCategory;
import com.orithos.modules.promotion.PromotionCriteria;
import com.orithos.modules.webhook.WebhookController;
import com.orithos.posapi.PosApiWebhookService;
import io.swagger.v3.oas.annotations.media.Schema;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiModelDocumentationTest {

    @Test
    void keyRequestAndResponseModelsDocumentEveryField() {
        List<Class<?>> models = List.of(
                Product.class, ProductPrice.class, ProductBarcode.class, ProductInventory.class,
                GiftCard.class, GiftCardMovement.class,
                Promotion.class, PromotionCriteria.class, PromotionCategory.class,
                com.orithos.modules.stocklist.StockListRow.class,
                ApiTokenView.class, ApiTokenAuditEntry.class, ApiTokenService.Created.class,
                ApiTokenController.CreateRequest.class,
                ApiScopeCatalog.Module.class, ApiScopeCatalog.ScopeGroup.class,
                WebhookController.CreateRequest.class, WebhookController.Created.class,
                PosApiWebhookService.RegistrationView.class, PosApiWebhookService.DeliveryView.class,
                PosApiWebhookService.TestDelivery.class);
        for (Class<?> model : models) {
            for (Field field : model.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) continue;
                Schema schema = schemaAnnotation(model, field);
                assertNotNull(schema, model.getSimpleName() + "." + field.getName());
                assertFalse(schema.description().isBlank(), model.getSimpleName() + "." + field.getName());
            }
        }
    }

    @Test
    void coreEnumsAndExamplesAreExplicit() throws Exception {
        Schema productStatus = Product.class.getDeclaredField("status").getAnnotation(Schema.class);
        assertEquals("ACTIVE", productStatus.example());
        assertTrue(productStatus.allowableValues().length >= 5);

        Schema giftStatus = GiftCard.class.getDeclaredField("status").getAnnotation(Schema.class);
        assertEquals("ACTIVE", giftStatus.example());
        assertTrue(giftStatus.allowableValues().length >= 4);

        Schema tokenStatus = schemaAnnotation(ApiTokenView.class,
                ApiTokenView.class.getDeclaredField("status"));
        assertEquals("active", tokenStatus.example());
        assertTrue(tokenStatus.allowableValues().length >= 3);
    }

    private static Schema schemaAnnotation(Class<?> type, Field field) {
        Schema direct = field.getAnnotation(Schema.class);
        if (direct != null) return direct;
        if (type.isRecord()) {
            for (RecordComponent component : type.getRecordComponents()) {
                if (component.getName().equals(field.getName())) {
                    return component.getAnnotation(Schema.class);
                }
            }
        }
        return null;
    }
}
