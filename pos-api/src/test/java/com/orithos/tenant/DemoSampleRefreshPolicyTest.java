package com.orithos.tenant;

import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DemoSampleRefreshPolicyTest {

    @Test
    void onlyExplicitlyConfiguredEnabledSubdomainsAutoRefresh() {
        DemoSampleRefreshPolicy policy = new DemoSampleRefreshPolicy(
                true, " demo , Cellar ", "Daily around 03:30");
        assertTrue(policy.appliesTo("demo"));
        assertTrue(policy.appliesTo(" DEMO "));
        assertTrue(policy.appliesTo("cellar"));
        assertTrue(policy.appliesTo("other") == false);
        assertFalse(policy.appliesTo(null));

        DemoSampleRefreshPolicy disabled = new DemoSampleRefreshPolicy(false, "demo", "label");
        assertFalse(disabled.appliesTo("demo"));
    }

    @Test
    void schedulerRefreshesOnlyAnActiveSampleDesignatedTenant() {
        DemoSampleRefreshPolicy policy = new DemoSampleRefreshPolicy(true, "demo", "Daily around 03:30");
        VendorMapper vendorMapper = mock(VendorMapper.class);
        TenantSampleDataService sampleData = mock(TenantSampleDataService.class);
        DemoSampleDataRefreshScheduler scheduler = new DemoSampleDataRefreshScheduler(policy, vendorMapper, sampleData);

        Vendor sample = new Vendor();
        sample.setId(165L);
        sample.setSubdomain("demo");
        sample.setStatus("active");
        sample.setInitialDataMode("sample");
        when(vendorMapper.findBySubdomain("demo")).thenReturn(sample);
        when(sampleData.status(165L)).thenReturn(Map.of("state", "active"));
        when(sampleData.refreshDesignatedDemo(165L)).thenReturn(Map.of(
                "state", "active", "datasetVersion", "v", "currentCounts", Map.of("products", 1)));
        scheduler.refreshDesignatedDemoSamples();
        verify(sampleData).refreshDesignatedDemo(165L);

        Vendor importStore = new Vendor();
        importStore.setId(166L);
        importStore.setSubdomain("demo");
        importStore.setStatus("active");
        importStore.setInitialDataMode("import");
        when(vendorMapper.findBySubdomain("demo")).thenReturn(importStore);
        scheduler.refreshDesignatedDemoSamples();
        verify(sampleData, never()).refreshDesignatedDemo(166L);

        // A user-created sample tenant is absent from the configured subdomains.
        assertFalse(policy.appliesTo("my-new-store"));
    }
}
