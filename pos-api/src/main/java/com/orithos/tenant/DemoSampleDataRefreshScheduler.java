package com.orithos.tenant;

import com.orithos.common.BusinessException;
import com.orithos.modules.vendor.Vendor;
import com.orithos.modules.vendor.VendorMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * Restores the designated shared demo store(s) to the baseline once a day.
 *
 * <p>The reset transaction shifts the whole sales history by whole days so the
 * latest sample business day lands on today in Australia/Melbourne. Only
 * explicitly configured subdomains whose initial data mode is {@code sample}
 * are touched; ordinary SaaS sample copies (owned by their users) never are.</p>
 */
@Component
public class DemoSampleDataRefreshScheduler {

    private static final Logger log = LoggerFactory.getLogger(DemoSampleDataRefreshScheduler.class);

    private final DemoSampleRefreshPolicy policy;
    private final VendorMapper vendorMapper;
    private final TenantSampleDataService sampleData;

    public DemoSampleDataRefreshScheduler(DemoSampleRefreshPolicy policy,
                                          VendorMapper vendorMapper,
                                          TenantSampleDataService sampleData) {
        this.policy = policy;
        this.vendorMapper = vendorMapper;
        this.sampleData = sampleData;
    }

    @Scheduled(cron = "${app.demo-sample-refresh.cron:0 30 3 * * *}",
            zone = "${app.demo-sample-refresh.zone:Australia/Melbourne}")
    public void refreshDesignatedDemoSamples() {
        if (!policy.enabled()) return;
        for (String subdomain : policy.subdomains()) {
            Vendor vendor = vendorMapper.findBySubdomain(subdomain);
            if (vendor == null) {
                log.warn("Scheduled demo sample refresh: configured store {} was not found", subdomain);
                continue;
            }
            if (!"sample".equalsIgnoreCase(vendor.getInitialDataMode())) {
                log.info("Scheduled demo sample refresh skipped {}: initial data mode is {}",
                        subdomain, vendor.getInitialDataMode());
                continue;
            }
            try {
                Map<String, Object> before = sampleData.status(vendor.getId());
                Object state = before.get("state");
                if (!"active".equals(state) && !"failed".equals(state)) {
                    log.info("Scheduled demo sample refresh skipped {}: state={}", subdomain, state);
                    continue;
                }
                Map<String, Object> after = sampleData.refreshDesignatedDemo(vendor.getId());
                log.info("Scheduled demo sample refresh completed subdomain={} vendorId={} state={} version={} counts={}",
                        subdomain, vendor.getId(), after.get("state"), after.get("datasetVersion"),
                        after.get("currentCounts"));
            } catch (BusinessException e) {
                log.warn("Scheduled demo sample refresh skipped {}: {}", subdomain, e.getMessage());
            } catch (Exception e) {
                log.error("Scheduled demo sample refresh failed subdomain={} vendorId={}", subdomain, vendor.getId(), e);
            }
        }
    }
}
