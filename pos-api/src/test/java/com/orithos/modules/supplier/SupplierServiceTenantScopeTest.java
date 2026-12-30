package com.orithos.modules.supplier;

import com.orithos.common.BusinessException;
import com.orithos.modules.customer.mapper.ContactMapper;
import com.orithos.common.BusinessTimezoneService;
import com.orithos.modules.register.Outlet;
import com.orithos.modules.register.OutletMapper;
import com.orithos.modules.supplier.mapper.SupplierAdditionalContactMapper;
import com.orithos.modules.supplier.mapper.SupplierAuthenticationMapper;
import com.orithos.security.AuthUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import java.util.List;

class SupplierServiceTenantScopeTest {

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void detailLookupUsesAuthenticatedTenant() {
        setUser(7L, 70L, 700L);
        SupplierMapper suppliers = mock(SupplierMapper.class);
        SupplierService service = service(suppliers, mock(OutletMapper.class));

        when(suppliers.findDetailByIdAndVendor(42L, 70L)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class, () -> service.getDetail(42L));

        assertEquals("Supplier not found.", error.getMessage());
        verify(suppliers).findDetailByIdAndVendor(42L, 70L);
        verifyNoMoreInteractions(suppliers);
    }

    @Test
    void updateRejectsSupplierOutsideAuthenticatedTenantBeforeWriting() {
        setUser(7L, 70L, 700L);
        SupplierMapper suppliers = mock(SupplierMapper.class);
        SupplierService service = service(suppliers, mock(OutletMapper.class));

        when(suppliers.findDetailByIdAndVendor(42L, 70L)).thenReturn(null);

        assertThrows(BusinessException.class, () -> service.update(42L, new SupplierDetail()));

        verify(suppliers).findDetailByIdAndVendor(42L, 70L);
        verifyNoMoreInteractions(suppliers);
    }

    @Test
    void createRequiresAnOutletOwnedByAuthenticatedTenant() {
        setUser(7L, 70L, 700L);
        SupplierMapper suppliers = mock(SupplierMapper.class);
        OutletMapper outlets = mock(OutletMapper.class);
        SupplierService service = service(suppliers, outlets);

        when(outlets.findByIdAndVendor(700L, 70L)).thenReturn(null);

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.create(new SupplierDetail()));

        assertEquals(40310, error.getCode());
        verify(outlets).findByIdAndVendor(700L, 70L);
        verifyNoInteractions(suppliers);
    }

    @Test
    void createRejectsDuplicateAbnWithinAuthenticatedTenant() {
        setUser(7L, 70L, 700L);
        SupplierMapper suppliers = mock(SupplierMapper.class);
        OutletMapper outlets = mock(OutletMapper.class);
        when(outlets.findByIdAndVendor(700L, 70L)).thenReturn(mock(Outlet.class));
        Supplier existing = new Supplier();
        existing.setName("Existing Distributor");
        when(suppliers.findMatchesByNameOrAbnForVendor(null, "123456789", 70L))
                .thenReturn(List.of(existing));
        SupplierService service = service(suppliers, outlets);
        SupplierDetail input = new SupplierDetail();
        input.setName("New Distributor");
        input.setBusinessNumber("123456789");

        BusinessException error = assertThrows(BusinessException.class, () -> service.create(input));

        assertEquals("ABN / Tax ID already belongs to Existing Distributor.", error.getMessage());
        verify(suppliers).findMatchesByNameOrAbnForVendor(null, "123456789", 70L);
        verifyNoMoreInteractions(suppliers);
    }

    @Test
    void supplierLeadTimeAcceptsSameDayAndDistinguishesAnExplicitClear() throws Exception {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        var sameDay = mapper.readValue("{\"leadTimeDays\":0}", SupplierDetail.class);
        var cleared = mapper.readValue("{\"leadTimeDays\":null}", SupplierDetail.class);
        var omitted = mapper.readValue("{}", SupplierDetail.class);
        org.junit.jupiter.api.Assertions.assertTrue(sameDay.isLeadTimeDaysProvided());
        org.junit.jupiter.api.Assertions.assertTrue(cleared.isLeadTimeDaysProvided());
        org.junit.jupiter.api.Assertions.assertFalse(omitted.isLeadTimeDaysProvided());
        assertEquals(0, mapper.valueToTree(sameDay).path("leadTimeDays").asInt(-1));
    }

    @Test
    void updateWithoutLeadTimePreservesDerivedProvenance() {
        setUser(7L, 70L, 700L);
        SupplierMapper suppliers = mock(SupplierMapper.class);
        SupplierService service = service(suppliers, mock(OutletMapper.class));
        SupplierDetail existing = new SupplierDetail();
        existing.setId(42L);
        existing.setOutletId(700L);
        existing.setName("Distributor");
        existing.setLeadTimeDays(14);
        existing.setLeadTimeSource(SupplierLeadTimeSource.DERIVED_PO_DUE_DATE);
        when(suppliers.findDetailByIdAndVendor(42L, 70L)).thenReturn(existing);
        SupplierDetail input = new SupplierDetail();
        input.setName("Distributor");

        service.update(42L, input);

        var captor = org.mockito.ArgumentCaptor.forClass(SupplierDetail.class);
        verify(suppliers).updateDetail(captor.capture());
        assertEquals(14, captor.getValue().getLeadTimeDays());
        assertEquals(SupplierLeadTimeSource.DERIVED_PO_DUE_DATE, captor.getValue().getLeadTimeSource());
        verify(suppliers, times(2)).findDetailByIdAndVendor(42L, 70L);
    }

    @Test
    void explicitLeadTimeBecomesManualAndExplicitNullClearsIt() {
        setUser(7L, 70L, 700L);
        SupplierMapper suppliers = mock(SupplierMapper.class);
        SupplierService service = service(suppliers, mock(OutletMapper.class));
        SupplierDetail existing = new SupplierDetail();
        existing.setId(42L);
        existing.setOutletId(700L);
        existing.setName("Distributor");
        existing.setLeadTimeDays(14);
        existing.setLeadTimeSource(SupplierLeadTimeSource.DERIVED_PO_DUE_DATE);
        when(suppliers.findDetailByIdAndVendor(42L, 70L)).thenReturn(existing);

        SupplierDetail confirmed = new SupplierDetail();
        confirmed.setName("Distributor");
        confirmed.setLeadTimeDays(9);
        service.update(42L, confirmed);
        var captor = org.mockito.ArgumentCaptor.forClass(SupplierDetail.class);
        verify(suppliers).updateDetail(captor.capture());
        assertEquals(9, captor.getValue().getLeadTimeDays());
        assertEquals(SupplierLeadTimeSource.MANUAL, captor.getValue().getLeadTimeSource());

        SupplierDetail cleared = new SupplierDetail();
        cleared.setName("Distributor");
        cleared.setLeadTimeDays(null);
        service.update(42L, cleared);
        verify(suppliers, times(2)).updateDetail(captor.capture());
        assertNull(captor.getValue().getLeadTimeDays());
        assertNull(captor.getValue().getLeadTimeSource());
    }

    private static SupplierService service(SupplierMapper suppliers, OutletMapper outlets) {
        return new SupplierService(suppliers, mock(ContactMapper.class),
                mock(SupplierAuthenticationMapper.class), mock(SupplierAdditionalContactMapper.class),
                mock(PasswordEncoder.class), outlets, mock(BusinessTimezoneService.class));
    }

    private static void setUser(Long id, Long vendorId, Long outletId) {
        var authentication = new UsernamePasswordAuthenticationToken(
                new AuthUser(id, "test-user", true, outletId, vendorId), null);
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
    }
}
