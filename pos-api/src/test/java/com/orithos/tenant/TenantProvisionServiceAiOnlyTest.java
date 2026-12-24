package com.orithos.tenant;

import com.orithos.modules.payment.PaymentMethodMapper;
import com.orithos.modules.register.Outlet;
import com.orithos.modules.register.OutletMapper;
import com.orithos.modules.register.RegisterMapper;
import com.orithos.modules.tax.TaxRateMapper;
import com.orithos.modules.user.UserService;
import com.orithos.modules.user.entity.User;
import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import com.orithos.modules.workspace.SignupIntent;
import com.orithos.modules.workspace.AiTrialService;
import com.orithos.modules.workspace.AuthorityEpochService;
import com.orithos.security.AccountTokenStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TenantProvisionServiceAiOnlyTest {
    private final VendorMapper vendors = mock(VendorMapper.class);
    private final OutletMapper outlets = mock(OutletMapper.class);
    private final UserService users = mock(UserService.class);
    private final TaxRateMapper taxRates = mock(TaxRateMapper.class);
    private final PaymentMethodMapper paymentMethods = mock(PaymentMethodMapper.class);
    private final RegisterMapper registers = mock(RegisterMapper.class);
    private final TenantSlugParser slugs = mock(TenantSlugParser.class);
    private final TenantProperties properties = mock(TenantProperties.class);
    private final AccountTokenStore accountTokens = mock(AccountTokenStore.class);
    private final AiTrialService aiTrials = mock(AiTrialService.class);
    private final AuthorityEpochService authorities = mock(AuthorityEpochService.class);
    private TenantProvisionService service;

    @BeforeEach
    void setUp() {
        service = new TenantProvisionService(
                vendors, outlets, users, taxRates, paymentMethods, registers,
                slugs, properties, accountTokens, aiTrials, authorities);
        when(slugs.normalizeSlug(anyString())).thenAnswer(inv -> inv.getArgument(0));
        when(slugs.isReserved(anyString())).thenReturn(false);
        when(vendors.countBySubdomain(anyString())).thenReturn(0L);
        when(properties.getTrialDays()).thenReturn(14);
        when(properties.storeUrl(anyString())).thenAnswer(inv -> "https://" + inv.getArgument(0) + ".orithos.test");
        when(vendors.insert(any(Vendor.class))).thenAnswer(inv -> {
            ((Vendor) inv.getArgument(0)).setId(77L);
            return 1;
        });
        when(outlets.insert(any(Outlet.class))).thenAnswer(inv -> {
            ((Outlet) inv.getArgument(0)).setId(88L);
            return 1;
        });
        when(users.create(any(User.class), anyString())).thenAnswer(inv -> {
            User owner = inv.getArgument(0);
            owner.setId(5L);
            return owner;
        });
        when(accountTokens.issue(anyLong(), eq(AccountTokenStore.PURPOSE_BOOTSTRAP), any(Duration.class)))
                .thenReturn("bootstrap-token");
    }

    private TenantProvisionService.ProvisionRequest req(SignupIntent intent, Boolean dummyData,
                                                        List<TenantProvisionService.OutletSpec> outletSpecs) {
        return new TenantProvisionService.ProvisionRequest(
                "Acme Cellars", "acme-ai", "Acme Owner", "owner", "owner@acme.test",
                "password123", null, null, outletSpecs, dummyData, intent);
    }

    @Test
    void aiIntentCreatesAnAiOnlyOutletWithoutRegistersPaymentsOrDemoData() {
        var result = service.provision(req(SignupIntent.AI, true, null));

        assertEquals("AI_ONLY", result.workspaceMode());
        assertEquals(77L, result.vendorId());
        assertEquals(88L, result.outletId());

        verify(outlets).updateWorkspaceMode(88L, 77L, "AI_ONLY");
        verify(aiTrials).createForAiSignup(eq(88L), eq(77L), any());
        verify(authorities, never()).registerNativeForNewOutlet(anyLong(), anyLong(), any());
        verify(registers, never()).insert(any());
        verify(paymentMethods, never()).insert(any());
        verify(taxRates, never()).insert(any());
        verify(outlets, times(1)).insert(any(Outlet.class));

        ArgumentCaptor<Vendor> vendor = ArgumentCaptor.forClass(Vendor.class);
        verify(vendors).insert(vendor.capture());
        assertFalse(vendor.getValue().getDummyDataRequested());
        assertEquals("empty", vendor.getValue().getInitialDataMode());
        assertFalse(vendor.getValue().getNativePosEnabled());
        // The legacy lifecycle flag can still say trial; workspace mode is separate.
        assertEquals("trial", vendor.getValue().getStatus());

        ArgumentCaptor<Outlet> outlet = ArgumentCaptor.forClass(Outlet.class);
        verify(outlets).insert(outlet.capture());
        assertEquals(77L, outlet.getValue().getVendorId());
        assertEquals("Acme Cellars", outlet.getValue().getName());
    }

    @Test
    void aiIntentRefusesMoreThanOneOutletAndKeepsRegisterCountOutOfTheFlow() {
        // registerCount is ignored for AI: even an explicit zero still creates one outlet with no registers.
        var result = service.provision(req(SignupIntent.AI, false,
                List.of(new TenantProvisionService.OutletSpec("Main Street", 0))));
        assertEquals("AI_ONLY", result.workspaceMode());
        verify(registers, never()).insert(any());

        var multi = req(SignupIntent.AI, false, List.of(
                new TenantProvisionService.OutletSpec("A", 1),
                new TenantProvisionService.OutletSpec("B", 1)));
        try {
            service.provision(multi);
            throw new AssertionError("expected one-outlet rejection");
        } catch (com.orithos.common.BusinessException expected) {
            assertTrue(expected.getMessage().contains("one outlet"));
        }
    }

    @Test
    void posIntentKeepsTheExistingFullPosProvisioning() {
        var result = service.provision(req(null, false,
                List.of(new TenantProvisionService.OutletSpec("Main Street", 2))));

        assertEquals("POS_ENABLED", result.workspaceMode());
        verify(outlets, never()).updateWorkspaceMode(anyLong(), anyLong(), anyString());
        verify(aiTrials, never()).createForAiSignup(anyLong(), anyLong(), any());
        verify(authorities).registerNativeForNewOutlet(eq(77L), eq(88L), any());
        verify(taxRates, times(1)).insert(any());
        verify(paymentMethods, times(1)).insert(any());
        verify(registers, times(2)).insert(any());
    }

    @Test
    void sampleModeAndItsLegacyBooleanArePersistedForANewPosStore() {
        service.provision(req(null, true, null));

        ArgumentCaptor<Vendor> vendor = ArgumentCaptor.forClass(Vendor.class);
        verify(vendors).insert(vendor.capture());
        assertTrue(vendor.getValue().getDummyDataRequested());
        assertEquals("sample", vendor.getValue().getInitialDataMode());
        assertTrue(vendor.getValue().getNativePosEnabled());

        service.provision(new TenantProvisionService.ProvisionRequest(
                "Import Cellars", "import-cellars", "Import Owner", "owner2", "owner2@acme.test",
                "password123", null, null, null, false, null, TenantInitialDataMode.IMPORT));
        verify(vendors, times(2)).insert(vendor.capture());
        assertFalse(vendor.getValue().getDummyDataRequested());
        assertEquals("import", vendor.getValue().getInitialDataMode());
    }

    @Test
    void initialDataModeParserAcceptsWireValuesAndLegacyInputs() {
        assertEquals(TenantInitialDataMode.SAMPLE, TenantInitialDataMode.resolve("sample", false));
        assertEquals(TenantInitialDataMode.IMPORT, TenantInitialDataMode.resolve("import", true));
        assertEquals(TenantInitialDataMode.EMPTY, TenantInitialDataMode.resolve("empty", true));
        assertEquals(TenantInitialDataMode.SAMPLE, TenantInitialDataMode.resolve(null, true));
        assertEquals(TenantInitialDataMode.EMPTY, TenantInitialDataMode.resolve(null, false));
        try {
            TenantInitialDataMode.parse("copy-live-data");
            throw new AssertionError("expected invalid mode rejection");
        } catch (com.orithos.common.BusinessException expected) {
            assertTrue(expected.getMessage().contains("initialDataMode"));
        }
    }
}
