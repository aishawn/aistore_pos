package com.orithos.modules.management;

import com.orithos.common.BusinessException;
import com.orithos.modules.backorder.ProductBackorder;
import com.orithos.modules.backorder.ProductBackorderController;
import com.orithos.modules.backorder.ProductBackorderMapper;
import com.orithos.modules.order.OrderReview;
import com.orithos.modules.order.OrderReviewController;
import com.orithos.modules.order.OrderReviewMapper;
import com.orithos.modules.pushdevice.PushDevice;
import com.orithos.modules.pushdevice.PushDeviceController;
import com.orithos.modules.pushdevice.PushDeviceMapper;
import com.orithos.modules.quickmenu.QuickMenuController;
import com.orithos.modules.quickmenu.QuickMenuItemMapper;
import com.orithos.modules.ticket.ShelfTicket;
import com.orithos.modules.ticket.ShelfTicketController;
import com.orithos.modules.ticket.ShelfTicketMapper;
import com.orithos.modules.ticket.TicketTemplate;
import com.orithos.modules.ticket.TicketTemplateController;
import com.orithos.modules.ticket.TicketTemplateMapper;
import com.orithos.modules.ticket.TicketTemplatePage;
import com.orithos.modules.ticket.TicketTemplatePageController;
import com.orithos.modules.ticket.TicketTemplatePageMapper;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.apache.ibatis.annotations.Select;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ManagementReadScopeTest {
    private static final long VENDOR_ID = 7L;
    private static final long OUTLET_ID = 70L;
    private static final long FOREIGN_ID = 9001L;

    private final QuickMenuItemMapper quickMenuMapper = mock(QuickMenuItemMapper.class);
    private final ShelfTicketMapper shelfTicketMapper = mock(ShelfTicketMapper.class);
    private final TicketTemplateMapper ticketTemplateMapper = mock(TicketTemplateMapper.class);
    private final TicketTemplatePageMapper ticketTemplatePageMapper =
            mock(TicketTemplatePageMapper.class);
    private final OrderReviewMapper orderReviewMapper = mock(OrderReviewMapper.class);
    private final PushDeviceMapper pushDeviceMapper = mock(PushDeviceMapper.class);
    private final ProductBackorderMapper backorderMapper = mock(ProductBackorderMapper.class);
    private final PermissionAccess permissions = mock(PermissionAccess.class);

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(42L, "manager", true, OUTLET_ID, VENDOR_ID), "test", List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void listsUseAuthenticatedOutletAndPermissions() {
        when(quickMenuMapper.findAll(OUTLET_ID, null)).thenReturn(List.of());
        when(shelfTicketMapper.findAll(OUTLET_ID)).thenReturn(List.of());
        when(ticketTemplateMapper.findAll(OUTLET_ID)).thenReturn(List.of());
        when(ticketTemplatePageMapper.findAll(OUTLET_ID, null)).thenReturn(List.of());
        when(orderReviewMapper.findAll(OUTLET_ID, null)).thenReturn(List.of());
        when(pushDeviceMapper.findAll(OUTLET_ID)).thenReturn(List.of());
        when(backorderMapper.findAll(OUTLET_ID, null)).thenReturn(List.of());

        new QuickMenuController(quickMenuMapper, permissions).list(null);
        new ShelfTicketController(shelfTicketMapper, permissions).list();
        new TicketTemplateController(ticketTemplateMapper, permissions).list();
        new TicketTemplatePageController(ticketTemplatePageMapper, permissions).list(null);
        new OrderReviewController(orderReviewMapper, permissions).list(null);
        new PushDeviceController(pushDeviceMapper, permissions).list();
        new ProductBackorderController(backorderMapper, permissions).list(null);

        verify(permissions, times(5)).requirePermission("settings.view");
        verify(permissions).requirePermission("stock.purchases");
        verify(permissions).requirePermission("stock.replenishment");
        verify(quickMenuMapper).findAll(OUTLET_ID, null);
        verify(shelfTicketMapper).findAll(OUTLET_ID);
        verify(ticketTemplateMapper).findAll(OUTLET_ID);
        verify(ticketTemplatePageMapper).findAll(OUTLET_ID, null);
        verify(orderReviewMapper).findAll(OUTLET_ID, null);
        verify(pushDeviceMapper).findAll(OUTLET_ID);
        verify(backorderMapper).findAll(OUTLET_ID, null);
    }

    @Test
    void foreignIdsReturnNotFound() {
        when(shelfTicketMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(ticketTemplateMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(ticketTemplatePageMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(orderReviewMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(pushDeviceMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(backorderMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);

        assertNotFound(() -> new ShelfTicketController(shelfTicketMapper, permissions).get(FOREIGN_ID));
        assertNotFound(() -> new TicketTemplateController(ticketTemplateMapper, permissions).get(FOREIGN_ID));
        assertNotFound(() -> new TicketTemplatePageController(ticketTemplatePageMapper, permissions)
                .get(FOREIGN_ID));
        assertNotFound(() -> new OrderReviewController(orderReviewMapper, permissions).get(FOREIGN_ID));
        assertNotFound(() -> new PushDeviceController(pushDeviceMapper, permissions).get(FOREIGN_ID));
        assertNotFound(() -> new ProductBackorderController(backorderMapper, permissions).get(FOREIGN_ID));
    }

    @Test
    void detailUsesAuthenticatedOutlet() {
        ShelfTicket ticket = new ShelfTicket();
        ticket.setId(5L);
        when(shelfTicketMapper.findById(5L, OUTLET_ID)).thenReturn(ticket);
        TicketTemplate template = new TicketTemplate();
        template.setId(6L);
        when(ticketTemplateMapper.findById(6L, OUTLET_ID)).thenReturn(template);
        TicketTemplatePage page = new TicketTemplatePage();
        page.setId(7L);
        when(ticketTemplatePageMapper.findById(7L, OUTLET_ID)).thenReturn(page);
        OrderReview review = new OrderReview();
        review.setId(8L);
        when(orderReviewMapper.findById(8L, OUTLET_ID)).thenReturn(review);
        PushDevice device = new PushDevice();
        device.setId(9L);
        when(pushDeviceMapper.findById(9L, OUTLET_ID)).thenReturn(device);
        ProductBackorder backorder = new ProductBackorder();
        backorder.setId(10L);
        when(backorderMapper.findById(10L, OUTLET_ID)).thenReturn(backorder);

        assertEquals(5L, new ShelfTicketController(shelfTicketMapper, permissions).get(5L).data().getId());
        assertEquals(6L, new TicketTemplateController(ticketTemplateMapper, permissions)
                .get(6L).data().getId());
        assertEquals(7L, new TicketTemplatePageController(ticketTemplatePageMapper, permissions)
                .get(7L).data().getId());
        assertEquals(8L, new OrderReviewController(orderReviewMapper, permissions).get(8L).data().getId());
        assertEquals(9L, new PushDeviceController(pushDeviceMapper, permissions).get(9L).data().getId());
        assertEquals(10L, new ProductBackorderController(backorderMapper, permissions)
                .get(10L).data().getId());
    }

    @Test
    void missingPermissionFailsBeforeMapperAccess() {
        doThrow(new BusinessException(40300, "forbidden"))
                .when(permissions).requirePermission(org.mockito.ArgumentMatchers.anyString());

        assertForbidden(() -> new QuickMenuController(quickMenuMapper, permissions).list(null));
        assertForbidden(() -> new ShelfTicketController(shelfTicketMapper, permissions).list());
        assertForbidden(() -> new TicketTemplateController(ticketTemplateMapper, permissions).list());
        assertForbidden(() -> new TicketTemplatePageController(ticketTemplatePageMapper, permissions)
                .list(null));
        assertForbidden(() -> new OrderReviewController(orderReviewMapper, permissions).list(null));
        assertForbidden(() -> new PushDeviceController(pushDeviceMapper, permissions).list());
        assertForbidden(() -> new ProductBackorderController(backorderMapper, permissions).list(null));

        verifyNoInteractions(quickMenuMapper, shelfTicketMapper, ticketTemplateMapper,
                ticketTemplatePageMapper, orderReviewMapper, pushDeviceMapper, backorderMapper);
    }

    @Test
    void missingOutletFailsBeforeMapperAccess() {
        SecurityContextHolder.clearContext();

        assertUnauthorized(() -> new QuickMenuController(quickMenuMapper, permissions).list(null));
        assertUnauthorized(() -> new ShelfTicketController(shelfTicketMapper, permissions).list());
        assertUnauthorized(() -> new TicketTemplateController(ticketTemplateMapper, permissions).list());
        assertUnauthorized(() -> new TicketTemplatePageController(ticketTemplatePageMapper, permissions)
                .list(null));
        assertUnauthorized(() -> new OrderReviewController(orderReviewMapper, permissions).list(null));
        assertUnauthorized(() -> new PushDeviceController(pushDeviceMapper, permissions).list());
        assertUnauthorized(() -> new ProductBackorderController(backorderMapper, permissions).list(null));

        verifyNoInteractions(quickMenuMapper, shelfTicketMapper, ticketTemplateMapper,
                ticketTemplatePageMapper, orderReviewMapper, pushDeviceMapper, backorderMapper);
    }

    @Test
    void mapperSqlFiltersByOutlet() throws Exception {
        assertSelectFiltersOutlet(QuickMenuItemMapper.class, "findAll");
        assertSelectFiltersOutlet(ShelfTicketMapper.class, "findAll", "findById");
        assertSelectFiltersOutlet(TicketTemplateMapper.class, "findAll", "findById");
        assertSelectFiltersOutlet(TicketTemplatePageMapper.class, "findAll", "findById");
        assertSelectFiltersOutlet(OrderReviewMapper.class, "findAll", "findById");
        assertSelectFiltersOutlet(PushDeviceMapper.class, "findAll", "findById");
        assertSelectFiltersOutlet(ProductBackorderMapper.class, "findAll", "findById");
    }

    private static void assertSelectFiltersOutlet(Class<?> mapperType, String... methods)
            throws Exception {
        for (String methodName : methods) {
            Method method = List.of(mapperType.getDeclaredMethods()).stream()
                    .filter(candidate -> candidate.getName().equals(methodName))
                    .findFirst()
                    .orElseThrow();
            String sql = String.join(" ", method.getAnnotation(Select.class).value());
            assertTrue(sql.contains("outlet_id = #{outletId}"),
                    mapperType.getSimpleName() + "." + methodName + ": " + sql);
        }
    }

    private static void assertNotFound(Executable executable) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, executable);
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }

    private static void assertForbidden(Executable executable) {
        BusinessException error = assertThrows(BusinessException.class, executable);
        assertEquals(40300, error.getCode());
    }

    private static void assertUnauthorized(Executable executable) {
        BusinessException error = assertThrows(BusinessException.class, executable);
        assertEquals(40100, error.getCode());
    }
}
