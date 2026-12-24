package com.orithos.modules.vendor;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class Vendor {
    private Long id;
    private String name;
    private String subdomain;
    private String status;
    private String url;
    private String businessType;
    private String contactName;
    private Long defaultTaxRateId;
    private LocalDateTime trialEndsAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Long outletId;
    private String r2Prefix;
    private Boolean dummyDataRequested;
    private LocalDateTime sampleDataClearedAt;
    /** sample | import | empty — chosen when the SaaS store is provisioned. */
    private String initialDataMode;
    /** True for self-serve POS stores provisioned after the native POS launch. */
    private Boolean nativePosEnabled;
}
