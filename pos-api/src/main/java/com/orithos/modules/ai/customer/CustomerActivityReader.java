package com.orithos.modules.ai.customer;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

/** Read-only queries for product-scoped customer activity and purchase lines. */
public interface CustomerActivityReader {

    ProductScope resolveProducts(String term, ProductSearch search, long vendorId, long outletId);

    ProductBuyerPage findProductBuyers(ProductScope scope, CustomerActivityQuestion.Metric metric,
                                       CustomerDirectoryReader.DateRange range, ZoneId zone,
                                       long vendorId, long outletId, int limit);

    List<CustomerMatch> findCustomerMatches(String search, long vendorId, long outletId, int limit);

    PurchaseHistoryPage findPurchaseHistory(long customerId, CustomerDirectoryReader.DateRange range,
                                            ZoneId zone, long vendorId, long outletId, int limit);

    CustomerValueSummary summarizeCustomerValue(CustomerDirectoryReader.DateRange range, ZoneId zone,
                                                 long vendorId, long outletId);

    FilteredCustomerPage findFilteredCustomers(CustomerFilterQuestion query,
                                               CustomerDirectoryReader.DateRange createdRange,
                                               LocalDate today, ZoneId zone,
                                               long vendorId, long outletId);

    List<PaymentLine> findCustomerPayments(long customerId, ZoneId zone, long outletId, int limit);

    List<RevisionLine> findCustomerRevisions(long customerId, long outletId, int limit);

    record ProductScope(List<Long> productIds, List<String> categoryNames, List<String> sampleProductNames,
                        int matchedProductCount, boolean tooBroad) {
        public ProductScope {
            productIds = productIds == null ? List.of() : List.copyOf(productIds);
            categoryNames = categoryNames == null ? List.of() : List.copyOf(categoryNames);
            sampleProductNames = sampleProductNames == null ? List.of() : List.copyOf(sampleProductNames);
        }

        public boolean empty() {
            return matchedProductCount == 0 || productIds.isEmpty();
        }
    }

    /** Name fragments and exact category names resolved against the current store. */
    record ProductSearch(List<String> nameTokens, List<String> categoryNames) {
        public ProductSearch {
            nameTokens = nameTokens == null ? List.of() : List.copyOf(nameTokens);
            categoryNames = categoryNames == null ? List.of() : List.copyOf(categoryNames);
        }
    }

    record ProductBuyer(long customerId, String name, BigDecimal units, BigDecimal salesAmount,
                        long orderCount, LocalDate lastPurchase) {}

    record ProductBuyerPage(List<ProductBuyer> rows, long totalCount) {}

    record CustomerMatch(long id, String name, String code) {}

    record PurchaseLine(long saleId, LocalDate purchaseDate, String productName,
                        BigDecimal quantity, BigDecimal lineTotal) {}

    record PurchaseHistoryPage(List<PurchaseLine> lines, long totalCount) {}

    record CustomerValueSummary(long totalCustomers, long purchasingCustomers, long totalOrders,
                                long repeatCustomers, BigDecimal totalSpend) {}

    record FilteredCustomer(long id, String name, String phone, String email, BigDecimal owing,
                            BigDecimal points, LocalDate birthday, String groupName,
                            LocalDateTime createdAt, LocalDate lastPurchase, long orderCount,
                            boolean allowMarketingEmails, long totalCount) {}

    record FilteredCustomerPage(List<FilteredCustomer> rows, long totalCount) {}

    record PaymentLine(long id, String source, Long saleId, String method, String status,
                       BigDecimal amount, LocalDateTime occurredAt, long totalCount) {}

    record RevisionLine(long id, String action, String fieldName, String oldValue, String newValue,
                        String summary, String userName, LocalDateTime createdAt, long totalCount) {}
}
