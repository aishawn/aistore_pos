package com.orithos.modules.ai.customer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

/** Read-only data access for the customer chat directory. */
public interface CustomerDirectoryReader {

    CustomerProfilePage findProfiles(CustomerDirectoryQuestion query, DateRange range, ZoneId zone,
                                     long vendorId, long outletId);

    long countProfiles(CustomerDirectoryQuestion query, DateRange range, ZoneId zone,
                       long vendorId, long outletId);

    SalesLinkage linkage(long vendorId, long outletId);

    record DateRange(LocalDate from, LocalDate to) {
        public DateRange {
            if (from == null || to == null || from.isAfter(to)) {
                throw new IllegalArgumentException("invalid date range");
            }
        }
    }

    record CustomerProfilePage(List<CustomerProfile> rows, long totalCount) {}

    record CustomerProfile(long id, String name, Map<CustomerField, Object> values) {}

    record Address(String line1, String line2, String suburb, String postcode, String region, String country) {
        public boolean blank() {
            return blank(line1) && blank(line2) && blank(suburb)
                    && blank(postcode) && blank(region) && blank(country);
        }

        private static boolean blank(String value) {
            return value == null || value.isBlank();
        }
    }

    record Addresses(Address billing, Address delivery) {
        public boolean blank() {
            return (billing == null || billing.blank()) && (delivery == null || delivery.blank());
        }
    }

    record SalesLinkage(long completedSales, long linkedSales, long linkedCustomers) {}
}
