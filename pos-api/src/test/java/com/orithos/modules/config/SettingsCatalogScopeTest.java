package com.orithos.modules.config;

import com.orithos.common.BusinessException;
import com.orithos.modules.customerdisplay.CustomerDisplay;
import com.orithos.modules.customerdisplay.CustomerDisplayController;
import com.orithos.modules.customerdisplay.CustomerDisplayMapper;
import com.orithos.modules.pricing.PriceSet;
import com.orithos.modules.pricing.PriceSetController;
import com.orithos.modules.pricing.PriceSetMapper;
import com.orithos.security.AuthUser;
import com.orithos.security.PermissionAccess;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SettingsCatalogScopeTest {
    private static final long OUTLET_ID = 87L;
    private static final long VENDOR_ID = 55L;
    private static final long FOREIGN_ID = 9001L;

    private final BarcodeTemplateMapper barcodeMapper = mock(BarcodeTemplateMapper.class);
    private final ReceiptMapper receiptMapper = mock(ReceiptMapper.class);
    private final StatementMapper statementMapper = mock(StatementMapper.class);
    private final TransfereeMapper transfereeMapper = mock(TransfereeMapper.class);
    private final CustomerDisplayMapper displayMapper = mock(CustomerDisplayMapper.class);
    private final PriceSetMapper priceSetMapper = mock(PriceSetMapper.class);
    private final PermissionAccess permissions = mock(PermissionAccess.class);

    @BeforeEach
    void authenticate() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        new AuthUser(42L, "admin", true, OUTLET_ID, VENDOR_ID), "test", List.of()));
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void catalogListsUseTheAuthenticatedOutlet() {
        when(barcodeMapper.findAll(OUTLET_ID)).thenReturn(List.of());
        when(receiptMapper.findAll(null, OUTLET_ID)).thenReturn(List.of());
        when(statementMapper.findAll(OUTLET_ID)).thenReturn(List.of(statement()));
        when(transfereeMapper.findAll(OUTLET_ID)).thenReturn(List.of());
        when(displayMapper.findAll(OUTLET_ID)).thenReturn(List.of());
        when(priceSetMapper.findAll(OUTLET_ID)).thenReturn(List.of());

        new BarcodeTemplateController(barcodeMapper, permissions).list();
        new ReceiptController(receiptMapper, permissions).list(null);
        new StatementController(statementMapper, permissions).list();
        new TransfereeController(transfereeMapper, permissions).list();
        new CustomerDisplayController(displayMapper, permissions).list();
        new PriceSetController(priceSetMapper, permissions).list();

        verify(barcodeMapper).findAll(OUTLET_ID);
        verify(receiptMapper).findAll(null, OUTLET_ID);
        verify(statementMapper).findAll(OUTLET_ID);
        verify(transfereeMapper).findAll(OUTLET_ID);
        verify(displayMapper).findAll(OUTLET_ID);
        verify(priceSetMapper).findAll(OUTLET_ID);
    }

    @Test
    void catalogCreatesAlwaysUseTheAuthenticatedOutlet() {
        BarcodeTemplate barcode = new BarcodeTemplate();
        barcode.setName("Shelf label");
        barcode.setOutletId(FOREIGN_ID);
        Receipt receipt = new Receipt();
        receipt.setName("Receipt");
        receipt.setOutletId(FOREIGN_ID);
        Statement statement = new Statement();
        statement.setName("Statement");
        statement.setOutletId(FOREIGN_ID);
        Transferee transferee = new Transferee();
        transferee.setName("Transferee");
        transferee.setOutletId(FOREIGN_ID);
        CustomerDisplay display = new CustomerDisplay();
        display.setName("Display");
        display.setOutletId(FOREIGN_ID);
        PriceSet priceSet = new PriceSet();
        priceSet.setName("Retail");
        priceSet.setOutletId(FOREIGN_ID);

        new BarcodeTemplateController(barcodeMapper, permissions).create(barcode);
        new ReceiptController(receiptMapper, permissions).create(receipt);
        new StatementController(statementMapper, permissions).create(statement);
        new TransfereeController(transfereeMapper, permissions).create(transferee);
        new CustomerDisplayController(displayMapper, permissions).create(display);
        new PriceSetController(priceSetMapper, permissions).create(priceSet);

        assertEquals(OUTLET_ID, barcode.getOutletId());
        assertEquals(OUTLET_ID, receipt.getOutletId());
        assertEquals(OUTLET_ID, statement.getOutletId());
        assertEquals(OUTLET_ID, transferee.getOutletId());
        assertEquals(OUTLET_ID, display.getOutletId());
        assertEquals(OUTLET_ID, priceSet.getOutletId());
        verify(barcodeMapper).insert(barcode);
        verify(receiptMapper).insert(receipt);
        verify(statementMapper).insert(statement);
        verify(transfereeMapper).insert(transferee);
        verify(displayMapper).insert(display);
        verify(priceSetMapper).insert(priceSet);
    }

    @Test
    void foreignCatalogIdsCannotBeRead() {
        when(receiptMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(statementMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(transfereeMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(displayMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);
        when(priceSetMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);

        assertNotFound(() -> new ReceiptController(receiptMapper, permissions).get(FOREIGN_ID));
        assertNotFound(() -> new StatementController(statementMapper, permissions).get(FOREIGN_ID));
        assertNotFound(() -> new TransfereeController(transfereeMapper, permissions).get(FOREIGN_ID));
        assertNotFound(() -> new CustomerDisplayController(displayMapper, permissions).get(FOREIGN_ID));
        assertNotFound(() -> new PriceSetController(priceSetMapper, permissions).get(FOREIGN_ID));
    }

    @Test
    void foreignCatalogIdsCannotBeMutatedOrCloned() {
        var barcodeController = new BarcodeTemplateController(barcodeMapper, permissions);
        var receiptController = new ReceiptController(receiptMapper, permissions);
        var statementController = new StatementController(statementMapper, permissions);
        var transfereeController = new TransfereeController(transfereeMapper, permissions);
        var displayController = new CustomerDisplayController(displayMapper, permissions);
        var priceSetController = new PriceSetController(priceSetMapper, permissions);

        assertNotFound(() -> barcodeController.update(FOREIGN_ID, new BarcodeTemplate()));
        assertNotFound(() -> barcodeController.delete(FOREIGN_ID));
        assertNotFound(() -> receiptController.update(FOREIGN_ID, new Receipt()));
        assertNotFound(() -> receiptController.delete(FOREIGN_ID));
        assertNotFound(() -> receiptController.clone(FOREIGN_ID));
        assertNotFound(() -> statementController.update(FOREIGN_ID, new Statement()));
        assertNotFound(() -> statementController.delete(FOREIGN_ID));
        assertNotFound(() -> statementController.clone(FOREIGN_ID));
        assertNotFound(() -> transfereeController.update(FOREIGN_ID, new Transferee()));
        assertNotFound(() -> transfereeController.delete(FOREIGN_ID));
        assertNotFound(() -> displayController.update(FOREIGN_ID, new CustomerDisplay()));
        assertNotFound(() -> displayController.delete(FOREIGN_ID));
        assertNotFound(() -> displayController.clone(FOREIGN_ID));
        assertNotFound(() -> priceSetController.update(FOREIGN_ID, new PriceSet()));
        assertNotFound(() -> priceSetController.delete(FOREIGN_ID));
        assertNotFound(() -> priceSetController.clone(FOREIGN_ID));

        verify(barcodeMapper).update(any(), org.mockito.ArgumentMatchers.eq(OUTLET_ID));
        verify(receiptMapper).update(any(), org.mockito.ArgumentMatchers.eq(OUTLET_ID));
        verify(statementMapper).update(any(), org.mockito.ArgumentMatchers.eq(OUTLET_ID));
        verify(transfereeMapper).update(any(), org.mockito.ArgumentMatchers.eq(OUTLET_ID));
        verify(displayMapper).update(any(), org.mockito.ArgumentMatchers.eq(OUTLET_ID));
        verify(priceSetMapper).update(any(), org.mockito.ArgumentMatchers.eq(OUTLET_ID));
    }

    @Test
    void priceSetParentMustBelongToTheCurrentOutlet() {
        PriceSet priceSet = new PriceSet();
        priceSet.setName("Retail");
        priceSet.setParentId(FOREIGN_ID);
        when(priceSetMapper.findById(FOREIGN_ID, OUTLET_ID)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class,
                () -> new PriceSetController(priceSetMapper, permissions).create(priceSet));

        assertEquals(40400, error.getCode());
        verify(priceSetMapper, never()).insert(any());
    }

    @Test
    void statementListSeedsTheDefaultForTheCurrentOutlet() {
        Statement seeded = statement();
        when(statementMapper.findAll(OUTLET_ID)).thenReturn(List.of(), List.of(seeded));

        new StatementController(statementMapper, permissions).list();

        verify(statementMapper).insert(any(Statement.class));
        verify(statementMapper, times(2)).findAll(OUTLET_ID);
    }

    private static Statement statement() {
        Statement statement = new Statement();
        statement.setId(FOREIGN_ID);
        statement.setName("Statement");
        statement.setOutletId(OUTLET_ID);
        return statement;
    }

    private static void assertNotFound(Executable executable) {
        ResponseStatusException error = assertThrows(ResponseStatusException.class, executable);
        assertEquals(HttpStatus.NOT_FOUND, error.getStatusCode());
    }
}
