package com.orithos.modules.product;

import com.orithos.common.AustraliaTime;
import com.orithos.common.BusinessException;
import com.orithos.modules.ai.pricing.PriceSuggestionService;
import com.orithos.modules.ai.pricing.PriceSuggestionView;
import com.orithos.modules.product.mapper.ProductCompetitionPriceMapper;
import com.orithos.modules.product.mapper.ProductMapper;
import com.orithos.posapi.PosApiWebhookService;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductControllerPriceReviewTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private ProductMapper mapper;
    private ProductActivityService activityService;
    private PriceSuggestionService priceSuggestions;
    private ProductController controller;

    @BeforeEach
    void setUp() {
        mapper = mock(ProductMapper.class);
        activityService = mock(ProductActivityService.class);
        priceSuggestions = mock(PriceSuggestionService.class);
        controller = new ProductController(mapper, mock(ProductService.class),
                mock(ProductCompetitionPriceMapper.class), mock(ProductImportService.class),
                activityService, mock(ProductCostLedger.class),
                mock(PosApiWebhookService.class), priceSuggestions);
        authenticate();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate() {
        var principal = new AuthUser(9L, "tenant-user", false, OUTLET_ID, VENDOR_ID);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    @Test
    void scopesTheQueueToTheAuthenticatedOutletAndTheLastTwentyEightBusinessDates() {
        when(mapper.pageBySoldUnits(any(), any(), any())).thenReturn(List.of());
        when(mapper.count(any())).thenReturn(3L);

        var result = controller.priceReview(0, 40, null);

        ArgumentCaptor<ProductQuery> query = ArgumentCaptor.forClass(ProductQuery.class);
        ArgumentCaptor<LocalDate> from = ArgumentCaptor.forClass(LocalDate.class);
        ArgumentCaptor<LocalDate> to = ArgumentCaptor.forClass(LocalDate.class);
        verify(mapper).pageBySoldUnits(query.capture(), from.capture(), to.capture());

        assertEquals(VENDOR_ID, query.getValue().getVendorId());
        assertEquals(OUTLET_ID, query.getValue().getOutletId());
        assertEquals("ACTIVE", query.getValue().getStatus());
        assertEquals(40, query.getValue().getSize());
        assertEquals(0, query.getValue().getOffset());
        assertEquals(1, query.getValue().getPage());
        assertEquals(AustraliaTime.today().minusDays(27), from.getValue());
        assertEquals(AustraliaTime.today().plusDays(1), to.getValue());
        assertEquals(3L, result.data().total());
    }

    @Test
    void keepsAnExplicitOffsetAndCapsThePageSize() {
        when(mapper.pageBySoldUnits(any(), any(), any())).thenReturn(List.of());
        when(mapper.count(any())).thenReturn(0L);

        controller.priceReview(80, 1000, "Shiraz");

        ArgumentCaptor<ProductQuery> query = ArgumentCaptor.forClass(ProductQuery.class);
        verify(mapper).pageBySoldUnits(query.capture(), any(), any());
        assertEquals(100, query.getValue().getSize());
        assertEquals(80, query.getValue().getOffset());
        assertEquals("Shiraz", query.getValue().getName());
    }

    @Test
    void requiresAnAuthenticatedOutlet() {
        SecurityContextHolder.clearContext();
        assertThrows(BusinessException.class, () -> controller.priceReview(0, 40, null));
    }

    @Test
    void suggestionBackedRaiseIsReevaluatedAndSavedWithThePriceTheReviewerSaw() {
        when(mapper.findByIdAndOutlet(1L, VENDOR_ID, OUTLET_ID)).thenReturn(mock(Product.class));
        when(priceSuggestions.suggestionForProduct(VENDOR_ID, OUTLET_ID, 1L, 0.30))
                .thenReturn(suggestion("s-1", "raise", 12.0));
        when(mapper.findDefaultPriceIdForOutlet(1L, OUTLET_ID)).thenReturn(55L);
        when(mapper.updatePriceByIdForOutletIfExpected(55L, OUTLET_ID, new BigDecimal("12.00"), new BigDecimal("10.00")))
                .thenReturn(1);

        controller.setDefaultPrice(1L, new ProductController.SetPriceRequest(
                new BigDecimal("12.00"), new BigDecimal("10.00"), "s-1", 0.30));

        verify(priceSuggestions).suggestionForProduct(VENDOR_ID, OUTLET_ID, 1L, 0.30);
        verify(mapper).updatePriceByIdForOutletIfExpected(
                55L, OUTLET_ID, new BigDecimal("12.00"), new BigDecimal("10.00"));
    }

    @Test
    void suggestionBackedEditRejectsAReviewStatusEvenWhenTheIdIsCurrent() {
        when(mapper.findByIdAndOutlet(1L, VENDOR_ID, OUTLET_ID)).thenReturn(mock(Product.class));
        when(priceSuggestions.suggestionForProduct(VENDOR_ID, OUTLET_ID, 1L, 0.30))
                .thenReturn(suggestion("s-1", "review_market", null));

        BusinessException error = assertThrows(BusinessException.class, () -> controller.setDefaultPrice(
                1L, new ProductController.SetPriceRequest(
                        new BigDecimal("12.00"), new BigDecimal("10.00"), "s-1", 0.30)));

        assertEquals("Only a verified raise, lower, or clearance suggestion can be applied. This suggestion is in review and must be handled manually.",
                error.getMessage());
        verify(mapper, never()).findDefaultPriceIdForOutlet(any(), any());
        verify(mapper, never()).updatePriceByIdForOutletIfExpected(any(), any(), any(), any());
    }

    @Test
    void suggestionBackedLowerIsReevaluatedAndApplied() {
        when(mapper.findByIdAndOutlet(1L, VENDOR_ID, OUTLET_ID)).thenReturn(mock(Product.class));
        when(priceSuggestions.suggestionForProduct(VENDOR_ID, OUTLET_ID, 1L, 0.30))
                .thenReturn(suggestion("s-lower", "lower", 9.5));
        when(mapper.findDefaultPriceIdForOutlet(1L, OUTLET_ID)).thenReturn(55L);
        when(mapper.updatePriceByIdForOutletIfExpected(55L, OUTLET_ID, new BigDecimal("9.50"), new BigDecimal("10.00")))
                .thenReturn(1);

        controller.setDefaultPrice(1L, new ProductController.SetPriceRequest(
                new BigDecimal("9.50"), new BigDecimal("10.00"), "s-lower", 0.30));

        verify(mapper).updatePriceByIdForOutletIfExpected(
                55L, OUTLET_ID, new BigDecimal("9.50"), new BigDecimal("10.00"));
    }

    @Test
    void suggestionBackedClearanceIsReevaluatedAndApplied() {
        when(mapper.findByIdAndOutlet(1L, VENDOR_ID, OUTLET_ID)).thenReturn(mock(Product.class));
        when(priceSuggestions.suggestionForProduct(VENDOR_ID, OUTLET_ID, 1L, 0.30))
                .thenReturn(suggestion("s-clearance", "clearance", 9.0));
        when(mapper.findDefaultPriceIdForOutlet(1L, OUTLET_ID)).thenReturn(55L);
        when(mapper.updatePriceByIdForOutletIfExpected(55L, OUTLET_ID, new BigDecimal("9.00"), new BigDecimal("10.00")))
                .thenReturn(1);

        controller.setDefaultPrice(1L, new ProductController.SetPriceRequest(
                new BigDecimal("9.00"), new BigDecimal("10.00"), "s-clearance", 0.30));

        verify(mapper).updatePriceByIdForOutletIfExpected(
                55L, OUTLET_ID, new BigDecimal("9.00"), new BigDecimal("10.00"));
    }

    @Test
    void suggestionBackedEditRejectsAStaleSuggestionId() {
        when(mapper.findByIdAndOutlet(1L, VENDOR_ID, OUTLET_ID)).thenReturn(mock(Product.class));
        when(priceSuggestions.suggestionForProduct(VENDOR_ID, OUTLET_ID, 1L, 0.30))
                .thenReturn(suggestion("s-2", "raise", 12.0));

        BusinessException error = assertThrows(BusinessException.class, () -> controller.setDefaultPrice(
                1L, new ProductController.SetPriceRequest(
                        new BigDecimal("12.00"), new BigDecimal("10.00"), "s-1", 0.30)));

        assertEquals("This price suggestion is no longer current. Refresh the suggestion before saving.",
                error.getMessage());
        verify(mapper, never()).updatePriceByIdForOutletIfExpected(any(), any(), any(), any());
    }

    @Test
    void suggestionBackedEditRequiresTheExpectedPrice() {
        when(mapper.findByIdAndOutlet(1L, VENDOR_ID, OUTLET_ID)).thenReturn(mock(Product.class));

        BusinessException error = assertThrows(BusinessException.class, () -> controller.setDefaultPrice(
                1L, new ProductController.SetPriceRequest(
                        new BigDecimal("12.00"), null, "s-1", 0.30)));

        assertEquals("A suggestion-backed price edit requires the price the reviewer saw (expectedPrice). Refresh the suggestion before saving.",
                error.getMessage());
        verify(mapper, never()).updatePriceByIdForOutletIfExpected(any(), any(), any(), any());
    }

    @Test
    void suggestionBackedEditRejectsAPriceDifferentFromTheServerSuggestion() {
        when(mapper.findByIdAndOutlet(1L, VENDOR_ID, OUTLET_ID)).thenReturn(mock(Product.class));
        when(priceSuggestions.suggestionForProduct(VENDOR_ID, OUTLET_ID, 1L, 0.30))
                .thenReturn(suggestion("s-1", "raise", 12.0));

        BusinessException error = assertThrows(BusinessException.class, () -> controller.setDefaultPrice(
                1L, new ProductController.SetPriceRequest(
                        new BigDecimal("99.00"), new BigDecimal("10.00"), "s-1", 0.30)));

        assertEquals("The submitted price does not match the current suggestion. Refresh the suggestion or save it as a manual price edit.",
                error.getMessage());
        verify(mapper, never()).updatePriceByIdForOutletIfExpected(any(), any(), any(), any());
    }

    private static PriceSuggestionView suggestion(String id, String status, Double suggestedPrice) {
        return new PriceSuggestionView(
                1L, "Shiraz", "SKU", null, null, null, null, 12.0, 4, 8.0, 10.0, 0.15,
                suggestedPrice, suggestedPrice == null ? null : 0.30, status, "reason", List.of(),
                null, null, null, null, 10.0, suggestedPrice,
                null, null, null, null, null, null, null, id, "hash",
                null, "OK", 11.0, null, 2, null);
    }
}
