package com.orithos.modules.product;

import com.orithos.common.AustraliaTime;
import com.orithos.common.BusinessException;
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

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ProductControllerPriceReviewTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;

    private ProductMapper mapper;
    private ProductActivityService activityService;
    private ProductController controller;

    @BeforeEach
    void setUp() {
        mapper = mock(ProductMapper.class);
        activityService = mock(ProductActivityService.class);
        controller = new ProductController(mapper, mock(ProductService.class),
                mock(ProductCompetitionPriceMapper.class), mock(ProductImportService.class),
                activityService, mock(ProductCostLedger.class),
                mock(PosApiWebhookService.class));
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
}
