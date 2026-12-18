package com.orithos.config;

import com.orithos.modules.apikey.ApiScopeCatalog;
import com.orithos.modules.auth.dto.TokenResponse;
import com.orithos.modules.buyingperiod.BuyingPeriod;
import com.orithos.modules.ai.retail.RetailShadowMark;
import com.orithos.modules.ai.retail.RetailShadowMarksController;
import com.orithos.modules.product.ShopfrontProductOfferService;
import com.orithos.modules.product.ProductActivityMapper;
import com.orithos.modules.supplychain.SupplySettingsView;
import com.orithos.modules.order.ReceiptExpiryReviewController;
import com.orithos.modules.report.DailySalesReport;
import com.orithos.modules.register.RetailRegisterController;
import com.orithos.modules.ai.sommelier.dto.RecommendResponse;
import com.orithos.modules.ai.dto.AiReportSnapshotResponse;
import com.orithos.modules.ai.dto.AssistantRequest;
import com.orithos.modules.backorder.ProductBackorder;
import com.orithos.modules.customer.CustomerStatement;
import com.orithos.modules.externalstocktake.ExternalStocktake;
import com.orithos.modules.ai.configstore.AiSlotValue;
import com.orithos.modules.quickmenu.QuickMenuItem;
import com.orithos.modules.pricing.PriceList;
import com.orithos.modules.stocktake.ExpressStocktakeDetail;
import com.orithos.modules.customerdisplay.CustomerDisplay;
import com.orithos.modules.config.Receipt;
import com.orithos.modules.utility.Notification;
import com.orithos.modules.tax.TaxRate;
import com.orithos.modules.stocklist.StockListService;
import com.orithos.modules.classification.Classification;
import com.orithos.modules.payment.RegisterPaymentMethodView;
import com.orithos.modules.order.ReceiveLineRequest;
import com.orithos.modules.utility.MailLog;
import com.orithos.modules.host.HostIdentifier;
import com.orithos.modules.customer.CustomerRecentSaleLine;
import com.orithos.modules.ai.sommelier.dto.WineProfileProductOption;
import com.orithos.modules.sell.dto.SellActionResponse;
import com.orithos.modules.sell.dto.SellActionRequest;
import com.orithos.modules.eftpos.dto.EftposConnectorCallbackRequest;
import com.orithos.modules.customer.CustomerStatementLine;
import com.orithos.modules.supplier.SupplierProductImportResult;
import com.orithos.modules.sale.dto.RefundRequest;
import com.orithos.modules.product.ProductImportResult;
import com.orithos.modules.ai.configstore.AiSlot;
import com.orithos.modules.ai.configstore.AiIntent;
import com.orithos.modules.ai.dto.UiAction;
import com.orithos.modules.ai.grocery.GroceryRecommendRequest;
import com.orithos.modules.auth.dto.InviteUserRequest;
import com.orithos.modules.config.CompanySettingsService;
import com.orithos.modules.config.Setting;
import com.orithos.modules.config.Statement;
import com.orithos.modules.config.Transferee;
import com.orithos.modules.customer.CustomerStatementsPreview;
import com.orithos.modules.order.PurchaseReceiptResult;
import com.orithos.modules.product.ProductOnHandSummary;
import com.orithos.modules.register.Register;
import com.orithos.modules.register.RegisterClosurePayment;
import com.orithos.modules.sale.dto.CheckoutQuoteResponse;
import com.orithos.modules.sell.dto.ParkSaleRequest;
import com.orithos.modules.user.UserController;
import com.orithos.modules.pricing.PriceListItem;
import com.orithos.modules.ai.sommelier.dto.WineCatalogueResponse;
import com.orithos.modules.stocktake.Stocktake;
import com.orithos.modules.report.Report;
import com.orithos.modules.host.HostConnection;
import com.orithos.modules.utility.FuturePrice;
import com.orithos.modules.utility.FutureCost;
import com.orithos.modules.eftpos.dto.UpsertRegisterEftposBindingRequest;
import com.orithos.modules.order.CreateCreditRequest;
import com.orithos.modules.order.CreateReturnRequest;
import com.orithos.modules.order.CreateTransferRequest;
import com.orithos.modules.product.ProductFilterOptions;
import com.orithos.modules.payment.PaymentMethod;
import com.orithos.modules.register.RegisterCashMovement;
import com.orithos.modules.ticket.TicketTemplate;
import com.orithos.modules.ai.invoice.InvoiceScanLine;
import com.orithos.modules.ai.sommelier.dto.IdentifyImageResponse;
import com.orithos.modules.apikey.ApiTokenAuditEntry;
import com.orithos.modules.apikey.ApiTokenController;
import com.orithos.modules.apikey.ApiTokenService;
import com.orithos.modules.apikey.ApiTokenView;
import com.orithos.modules.ai.dto.AssistantResponse;
import com.orithos.modules.ai.dto.AssistantCard;
import com.orithos.modules.ai.command.AiCommandDtos;
import com.orithos.modules.ai.forecast.ForecastDtos;
import com.orithos.modules.ai.forecast.StockoutLossView;
import com.orithos.modules.ai.grocery.GroceryRecommendCard;
import com.orithos.modules.ai.invoice.InvoiceScanResponse;
import com.orithos.modules.ai.invoice.InvoiceScanSessionDtos;
import com.orithos.modules.ai.managerbrief.AiManagerDailyBriefResponse;
import com.orithos.modules.ai.report.AiReportMetricsResponse;
import com.orithos.modules.ai.replenishment.AssistantReplenishmentPreviewResponse;
import com.orithos.modules.ai.replenishment.AssistantStoreOpportunitiesBriefResponse;
import com.orithos.modules.ai.replenishment.ReplenishmentWorkspaceView;
import com.orithos.modules.ai.replenishment.ReplenishmentSuggestion;
import com.orithos.modules.ai.retail.AiReplenishmentDraftDtos;
import com.orithos.modules.ai.retail.RetailShadowDtos;
import com.orithos.modules.ai.sommelier.dto.RecommendCard;
import com.orithos.modules.ai.sommelier.CustomerWineProfile;
import com.orithos.modules.ai.sommelier.dto.RecommendRequest;
import com.orithos.modules.ai.sommelier.dto.WineCatalogueRow;
import com.orithos.modules.ai.sommelier.dto.WineAssistantResponse;
import com.orithos.modules.bulkprice.BulkPriceEditRow;
import com.orithos.modules.cappedpricing.CappedPriceRow;
import com.orithos.modules.bulkprice.BulkPriceEditService;
import com.orithos.modules.customer.Customer;
import com.orithos.modules.customer.CustomerDetail;
import com.orithos.modules.customer.CustomerGroup;
import com.orithos.modules.customer.CustomerGroupRevision;
import com.orithos.modules.customer.CustomerRevision;
import com.orithos.modules.customerpayment.CustomerPayment;
import com.orithos.modules.customerpayment.CustomerPaymentAllocation;
import com.orithos.modules.giftcard.GiftCard;
import com.orithos.modules.giftcard.GiftCardMovement;
import com.orithos.modules.integration.connector.ConnectorService;
import com.orithos.modules.eftpos.dto.RegisterEftposBindingView;
import com.orithos.modules.eftpos.dto.EftposAttemptView;
import com.orithos.modules.order.CreateOrderRequest;
import com.orithos.modules.order.CreateReceiveRequest;
import com.orithos.modules.order.Order;
import com.orithos.modules.order.OrderProduct;
import com.orithos.modules.product.Product;
import com.orithos.modules.product.ProductController;
import com.orithos.modules.product.CompetitorAutomationController;
import com.orithos.modules.product.ProductRevision;
import com.orithos.modules.product.ProductBarcode;
import com.orithos.modules.product.ProductInventory;
import com.orithos.modules.product.ProductPrice;
import com.orithos.modules.product.CompetitorPriceObservation;
import com.orithos.modules.product.CompetitorAutomationService;
import com.orithos.modules.product.CompetitorPriceController;
import com.orithos.modules.product.CompetitorPriceOverviewService;
import com.orithos.modules.product.CompetitorSourceView;
import com.orithos.modules.promotion.Promotion;
import com.orithos.modules.promotion.PromotionCategory;
import com.orithos.modules.promotion.PromotionCriteria;
import com.orithos.modules.register.RegisterClosure;
import com.orithos.modules.register.Outlet;
import com.orithos.modules.register.RegisterSession;
import com.orithos.modules.register.RegisterSessionSummary;
import com.orithos.modules.sale.Sale;
import com.orithos.modules.sale.SaleItem;
import com.orithos.modules.sale.SalePayment;
import com.orithos.modules.sale.dto.CheckoutResponse;
import com.orithos.modules.sale.dto.CheckoutRequest;
import com.orithos.modules.sale.dto.RefundResponse;
import com.orithos.modules.stocktake.StocktakeProduct;
import com.orithos.modules.stocktake.StocktakeProductLine;
import com.orithos.modules.supplier.Supplier;
import com.orithos.modules.supplier.SupplierAdditionalContact;
import com.orithos.modules.supplier.SupplierDetail;
import com.orithos.modules.ticket.TicketTemplatePage;
import com.orithos.modules.supplychain.SupplyPlanView;
import com.orithos.modules.supplychain.SupplyChainController;
import com.orithos.modules.supplychain.SupplyChainRows;
import com.orithos.modules.user.entity.User;
import com.orithos.modules.utility.SecurityEvent;
import com.orithos.modules.webhook.WebhookController;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.tenant.PlatformAdminAuditEntry;
import com.orithos.tenant.AdminTenantController;
import com.orithos.tenant.PlatformAlert;
import com.orithos.tenant.PlatformFailureEvent;
import com.orithos.tenant.PublicSignupController;
import com.orithos.tenant.TenantProvisionAttemptDetails;
import com.orithos.tenant.TenantProvisionAttemptStep;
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
                CustomerDetail.class, Customer.class, CustomerGroup.class,
                CustomerPayment.class, CustomerPaymentAllocation.class,
                Sale.class, SaleItem.class, SalePayment.class, CheckoutResponse.class, RefundResponse.class,
                BulkPriceEditRow.class, BulkPriceEditService.PriceUpdate.class,
                GiftCard.class, GiftCardMovement.class,
                Promotion.class, PromotionCriteria.class, PromotionCategory.class,
                Supplier.class, SupplierDetail.class, SupplierAdditionalContact.class,
                Order.class, OrderProduct.class, Order.ReceivedBatch.class,
                CompetitorPriceObservation.class, CompetitorSourceView.class,
                ReplenishmentWorkspaceView.ReplenishmentWorkspaceProduct.class,
                RecommendCard.class, WineAssistantResponse.class,
                CompetitorPriceOverviewService.Quote.class,
                CompetitorPriceController.ObservationRequest.class,
                CompetitorAutomationService.AutomatedObservation.class,
                SupplyPlanView.class, SupplyPlanView.SupplierGroup.class,
                SupplyPlanView.EmailDraft.class, SupplyPlanView.Line.class,
                InvoiceScanSessionDtos.SessionView.class, InvoiceScanResponse.class,
                AssistantResponse.class, WineCatalogueRow.class,
                CompetitorPriceOverviewService.SourceView.class,
                AiReplenishmentDraftDtos.Result.class, ReplenishmentWorkspaceView.class,
                AssistantReplenishmentPreviewResponse.class,
                AssistantStoreOpportunitiesBriefResponse.class,
                AssistantStoreOpportunitiesBriefResponse.OpportunitiesSalesSection.class,
                AssistantStoreOpportunitiesBriefResponse.OpportunitiesReplenishmentSection.class,
                InvoiceScanSessionDtos.SaveRequest.class,
                GroceryRecommendCard.class,
                PlatformFailureEvent.class, PlatformAdminAuditEntry.class, PlatformAlert.class,
                TenantProvisionAttemptDetails.class,
                RetailShadowDtos.Snapshot.class, RetailShadowDtos.PricingLine.class,
                CompetitorPriceOverviewService.RunView.class,
                CompetitorPriceOverviewService.SourcePrice.class,
                CompetitorPriceOverviewService.ItemView.class,
                AiManagerDailyBriefResponse.Card.class, RegisterClosure.class,
                InvoiceScanSessionDtos.PatchRequest.class,
                SupplyChainRows.DealRow.class, SupplyChainController.DealBody.class,
                ReplenishmentWorkspaceView.InventoryHistory.class,
                RecommendRequest.class, CustomerWineProfile.class, CreateReceiveRequest.class,
                CreateOrderRequest.class, User.class, CappedPriceRow.class,
                SupplyChainRows.PriceRow.class, InvoiceScanSessionDtos.LineView.class,
                ForecastDtos.RevenueResponse.class, RegisterSessionSummary.class,
                RegisterSessionSummary.Tender.class, RegisterEftposBindingView.class,
                AdminTenantController.AdminProvisionRequest.class, ConnectorService.SourceRequest.class,
                ReplenishmentSuggestion.class, CheckoutRequest.class, CheckoutRequest.Item.class,
                Outlet.class, RegisterSession.class, TicketTemplatePage.class,
                AssistantCard.class, SecurityEvent.class, InvoiceScanSessionDtos.LineInput.class,
                AiManagerDailyBriefResponse.class, TenantProvisionAttemptStep.class,
                CompetitorPriceOverviewService.Summary.class,
                PublicSignupController.SignupRequest.class,
                AiReportMetricsResponse.PathMetric.class,
                CompetitorPriceOverviewService.Comparison.class,
                CompetitorPriceOverviewService.Overview.class,
                AiCommandDtos.CommandResponse.class,
                StocktakeProductLine.class, StocktakeProduct.class,
                StockoutLossView.class, StockoutLossView.Item.class,
                CompetitorAutomationController.RunFinishRequest.class,
                ProductRevision.class, CustomerRevision.class, CustomerGroupRevision.class,
                EftposAttemptView.class,
                UpsertRegisterEftposBindingRequest.class, ProductFilterOptions.class,
                RetailShadowDtos.Metrics.class, RetailShadowDtos.DataGate.class,
                CreateTransferRequest.class, CreateReturnRequest.class, CreateCreditRequest.class,
                TokenResponse.UserInfo.class, TicketTemplate.class, RegisterCashMovement.class,
                PaymentMethod.class, InvoiceScanLine.class, IdentifyImageResponse.class,
                CompetitorPriceController.SourcePermissionRequest.class,
                ReplenishmentWorkspaceView.SalesHistory.class, SupplyChainController.PriceBody.class,
                CustomerStatement.class, ProductBackorder.class, ExternalStocktake.class,
                AiSlotValue.class, UserController.UpdateUserRequest.class, PriceListItem.class,
                AiManagerDailyBriefResponse.DataQuality.class,
                WineCatalogueResponse.WineCatalogueSummary.class,
                TokenResponse.class, AiReportMetricsResponse.class, Stocktake.class,
                AiIntent.class, Report.class, HostConnection.class,
                FuturePrice.class, FutureCost.class,
                BuyingPeriod.class, ProductActivityMapper.OrderLine.class,
                ProductActivityMapper.SaleLine.class, RetailShadowMark.class,
                ShopfrontProductOfferService.Offer.class, ProductController.InventoryRow.class,
                UserController.CreateUserRequest.class, AiReportSnapshotResponse.class,
                SupplySettingsView.class, CompetitorPriceController.SuggestionInteractionRequest.class,
                SupplyChainRows.RuleRow.class, SupplyChainRows.PrefRow.class,
                ReceiptExpiryReviewController.Review.class,
                RetailShadowDtos.Replenishment.class, RetailShadowDtos.Pricing.class,
                RetailShadowDtos.PricingSummary.class, RetailShadowMarksController.MarkRequest.class,
                AiReplenishmentDraftDtos.DraftOrder.class, DailySalesReport.class,
                RetailRegisterController.StoreDateTimeOptions.class,
                RetailRegisterController.SalePolicy.class, RecommendResponse.class,
                AssistantRequest.class,
                AiSlot.class, Transferee.class, Register.class, Statement.class, Setting.class,
                AiCommandDtos.CommandItem.class, RegisterClosurePayment.class,
                InviteUserRequest.class, CompanySettingsService.SettingView.class,
                ForecastDtos.Response.class, ForecastDtos.Point.class, PurchaseReceiptResult.class,
                ParkSaleRequest.class, CompetitorAutomationController.ObservationBatch.class,
                InvoiceScanSessionDtos.LinkPurchaseRequest.class, ConnectorService.FinishRequest.class,
                CheckoutQuoteResponse.class, UiAction.class,
                CompetitorPriceController.SourcePreferenceRequest.class,
                CompetitorPriceController.ReviewRequest.class, RetailShadowDtos.Run.class,
                ProductOnHandSummary.class, SupplyChainController.PreferenceBody.class,
                AiReportMetricsResponse.Highlights.class, GroceryRecommendRequest.class,
                CustomerStatementsPreview.class,
                QuickMenuItem.class, PriceList.class, ExpressStocktakeDetail.class,
                CustomerDisplay.class, Receipt.class, Notification.class, TaxRate.class,
                StockListService.StockListUpdate.class, Classification.class,
                WineCatalogueResponse.class, RegisterPaymentMethodView.class,
                ReceiveLineRequest.class, MailLog.class, HostIdentifier.class,
                CustomerRecentSaleLine.class,
                WineProfileProductOption.class, SellActionResponse.class,
                CompetitorAutomationController.LookupBatch.class,
                ReplenishmentWorkspaceView.Forecast.class,
                EftposConnectorCallbackRequest.class, CustomerStatementLine.class,
                ReplenishmentWorkspaceView.CatalogueCoverage.class,
                RetailShadowDtos.Capability.class, SupplierProductImportResult.class,
                SellActionRequest.class, SupplyChainController.RuleBody.class,
                RefundRequest.class, ReplenishmentWorkspaceView.PurchaseWorkflow.class,
                ProductImportResult.class,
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

        Schema saleStatus = Sale.class.getDeclaredField("status").getAnnotation(Schema.class);
        assertEquals("COMPLETED", saleStatus.example());
        assertTrue(saleStatus.allowableValues().length >= 4);

        Schema paymentStatus = CustomerPayment.class.getDeclaredField("status").getAnnotation(Schema.class);
        assertEquals("COMPLETED", paymentStatus.example());
        assertTrue(paymentStatus.allowableValues().length >= 2);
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
