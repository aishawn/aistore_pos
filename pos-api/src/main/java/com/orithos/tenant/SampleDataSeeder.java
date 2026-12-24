package com.orithos.tenant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.orithos.common.BusinessException;
import org.postgresql.PGConnection;
import org.postgresql.copy.CopyManager;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Date;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Writes the reviewed sample snapshot into a newly-created tenant's first outlet.
 *
 * <p>The snapshot is a checked-in, offline-exported artefact derived from the
 * SCA store. This service never reads another tenant at runtime, never calls the
 * crawler and never copies credentials, integration mappings, notes, receipts,
 * customers' contact details or supplier contacts. Rows are bulk-loaded through
 * PostgreSQL COPY with freshly allocated ids; the ordinary checkout/stock services
 * are deliberately bypassed because this is an opening data image, not a sale.</p>
 */
@Service
public class SampleDataSeeder {

    public static final String SNAPSHOT_RESOURCE = "sample-data/sca-sample.json.gz";
    private static final int BATCH_SIZE = 500;

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public SampleDataSeeder(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /**
     * Seed an empty, freshly provisioned first outlet. Runs in its own
     * transaction so a failed seed never leaves a partially written sample store.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Map<String, Object> seedNewTenant(long vendorId, long outletId, long ownerId) {
        Snapshot snapshot = loadSnapshot();
        return seedInternal(snapshot, vendorId, outletId, ownerId, false);
    }

    /**
     * Restore a sample store's first outlet to the snapshot baseline.
     * Destructive: removes ALL catalogue, stock, sales, customers and suppliers
     * for that outlet, including any test changes made after the original seed.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Map<String, Object> resetToBaseline(long vendorId, long outletId, long actorUserId) {
        Snapshot snapshot = loadSnapshot();
        jdbc.queryForObject("SELECT pg_advisory_xact_lock(?, ?)", Object.class, 774412, (int) vendorId);
        deleteOutletBusinessData(vendorId, outletId);
        return seedInternal(snapshot, vendorId, outletId, actorUserId, true);
    }

    /** Metadata for the checked-in snapshot, used to record a queued seed before it runs. */
    public SnapshotInfo snapshotInfo() {
        Snapshot snapshot = loadSnapshot();
        return new SnapshotInfo(snapshot.datasetKey(), snapshot.datasetVersion(),
                text(snapshot.root(), "source_store_key"));
    }

    public record SnapshotInfo(String datasetKey, String datasetVersion, String sourceStoreKey) {
    }

    private Map<String, Object> seedInternal(Snapshot snapshot, long vendorId, long outletId,
                                             long ownerId, boolean alreadyLockedAndCleaned) {
        if (!alreadyLockedAndCleaned) {
            jdbc.queryForObject("SELECT pg_advisory_xact_lock(?, ?)", Object.class, 774412, (int) vendorId);
            // Guard against accidentally seeding a store that already contains business data.
            Integer existingProducts = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM product WHERE outlet_id = ?", Integer.class, outletId);
            Integer existingSales = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM sale WHERE outlet_id = ?", Integer.class, outletId);
            Integer existingCustomers = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM customer WHERE outlet_id = ?", Integer.class, outletId);
            if ((existingProducts != null && existingProducts > 0)
                    || (existingSales != null && existingSales > 0)
                    || (existingCustomers != null && existingCustomers > 0)) {
                throw new IllegalStateException("The outlet already contains business data and cannot be seeded.");
            }
        }

        JsonNode root = snapshot.root;
        long shiftDays = ChronoUnit.DAYS.between(
                LocalDate.parse(text(root, "anchor_business_date")),
                LocalDate.now(ZoneId.of(text(root, "timezone"))));
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());

        List<Long> targetRegisters = jdbc.queryForList(
                "SELECT id FROM register WHERE outlet_id = ? AND deleted_at IS NULL ORDER BY id", Long.class, outletId);
        if (targetRegisters.isEmpty()) {
            throw new BusinessException(50001, "Cannot seed sample data: the new outlet has no register.");
        }

        // The signup flow creates one default GST rate and one Cash method per outlet.
        // Sample rows carry their own complete, mapped dictionaries, so replace them
        // only for the outlet being seeded rather than merging duplicate names.
        jdbc.update("DELETE FROM register_payment_method WHERE outlet_id = ?", outletId);
        jdbc.update("DELETE FROM tax_rate WHERE outlet_id = ?", outletId);
        jdbc.update("DELETE FROM payment_method WHERE outlet_id = ?", outletId);

        Map<Long, Long> taxMap = insertDictionaries(
                "tax_rate",
                "INSERT INTO tax_rate (id, name, amount, is_default, deleted_at, outlet_id) VALUES (?, ?, ?, ?, ?, ?)",
                root.get("tax_rates"),
                (node, newId, rows) -> rows.add(new Object[]{
                        newId, text(node, "name"), decimal(node, "amount"), integer(node, "is_default"),
                        timestamp(text(node, "deleted_at"), 0), outletId
                }));
        Map<Long, Long> paymentMap = insertDictionaries(
                "payment_method",
                "INSERT INTO payment_method (id, name, type, surcharge, always_open_drawer, always_print, use_rounding, "
                        + "default_pay_exact, background_colour, text_colour, deleted_at, outlet_id) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                root.get("payment_methods"),
                (node, newId, rows) -> rows.add(new Object[]{
                        newId, text(node, "name"), text(node, "type"), decimal(node, "surcharge"),
                        integer(node, "always_open_drawer"), integer(node, "always_print"),
                        integer(node, "use_rounding"), integer(node, "default_pay_exact"),
                        text(node, "background_colour"), text(node, "text_colour"),
                        timestamp(text(node, "deleted_at"), 0), outletId
                }));
        Map<Long, Long> categoryMap = insertDictionaries(
                "category",
                "INSERT INTO category (id, name, deleted_at, outlet_id) VALUES (?, ?, ?, ?)",
                root.get("categories"),
                (node, newId, rows) -> rows.add(new Object[]{
                        newId, text(node, "name"), timestamp(text(node, "deleted_at"), 0), outletId
                }));
        Map<Long, Long> brandMap = insertDictionaries(
                "brand",
                "INSERT INTO brand (id, name, deleted_at, outlet_id) VALUES (?, ?, ?, ?)",
                root.get("brands"),
                (node, newId, rows) -> rows.add(new Object[]{
                        newId, text(node, "name"), timestamp(text(node, "deleted_at"), 0), outletId
                }));
        Map<Long, Long> familyMap = insertDictionaries(
                "family",
                "INSERT INTO family (id, name, deleted_at, outlet_id) VALUES (?, ?, ?, ?)",
                root.get("families"),
                (node, newId, rows) -> rows.add(new Object[]{
                        newId, text(node, "name"), timestamp(text(node, "deleted_at"), 0), outletId
                }));
        Map<Long, Long> tagMap = insertDictionaries(
                "tag",
                "INSERT INTO tag (id, name, deleted_at, outlet_id) VALUES (?, ?, ?, ?)",
                root.get("tags"),
                (node, newId, rows) -> rows.add(new Object[]{
                        newId, text(node, "name"), timestamp(text(node, "deleted_at"), 0), outletId
                }));
        Map<Long, Long> customerGroupMap = insertDictionaries(
                "customer_group",
                "INSERT INTO customer_group (id, name, loyalty_enabled, loyalty_rate, disable_promotions, "
                        + "allow_account_sales, account_limit, auto_print_receipt, auto_print_parked_receipt, "
                        + "auto_email_receipt, auto_print_payment_receipt, require_order_reference, credit_terms, "
                        + "deleted_at, outlet_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                root.get("customer_groups"),
                (node, newId, rows) -> rows.add(new Object[]{
                        newId, text(node, "name"), integer(node, "loyalty_enabled"),
                        decimal(node, "loyalty_rate"), integer(node, "disable_promotions"),
                        integer(node, "allow_account_sales"), decimal(node, "account_limit"),
                        integer(node, "auto_print_receipt"), integer(node, "auto_print_parked_receipt"),
                        integer(node, "auto_email_receipt"), integer(node, "auto_print_payment_receipt"),
                        integer(node, "require_order_reference"), text(node, "credit_terms"),
                        timestamp(text(node, "deleted_at"), 0), outletId
                }));

        // Anonymised customers: only the shape needed for loyalty/account sales remains.
        List<Long> customerIds = allocateIds("customer", root.get("customers").size());
        Map<Long, Long> customerMap = new HashMap<>();
        List<Object[]> customerRows = new ArrayList<>();
        for (int i = 0; i < root.get("customers").size(); i++) {
            JsonNode node = root.get("customers").get(i);
            long newId = customerIds.get(i);
            customerMap.put(node.get("id").asLong(), newId);
            customerRows.add(new Object[]{
                    // customer.active_code is a GLOBAL unique generated column (not outlet scoped).
                    // Never reuse the snapshot's code across tenants: namespace it by vendor id.
                    newId, text(node, "name"), String.format(Locale.ROOT, "SAMPLE-%d-C-%03d", vendorId, i + 1),
                    mapped(customerGroupMap, longNode(node, "customer_group_id")),
                    integer(node, "loyalty_enabled"), decimal(node, "loyalty_rate"),
                    decimal(node, "loyalty_points"), integer(node, "disable_promotions"),
                    decimal(node, "account_limit"), integer(node, "override_customer_group"),
                    0, timestamp(text(node, "deleted_at"), 0), outletId
            });
        }
        insertRows("INSERT INTO customer (id, name, code, customer_group_id, loyalty_enabled, loyalty_rate, "
                + "loyalty_points, disable_promotions, account_limit, override_customer_group, allow_marketing_emails, "
                + "deleted_at, outlet_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", customerRows);

        // Anonymised suppliers: names/codes/emails/contacts/notes are intentionally absent.
        List<Long> supplierIds = allocateIds("supplier", root.get("suppliers").size());
        Map<Long, Long> supplierMap = new HashMap<>();
        List<Object[]> supplierRows = new ArrayList<>();
        for (int i = 0; i < root.get("suppliers").size(); i++) {
            JsonNode node = root.get("suppliers").get(i);
            long newId = supplierIds.get(i);
            supplierMap.put(node.get("id").asLong(), newId);
            supplierRows.add(new Object[]{
                    newId, text(node, "name"), text(node, "status"), decimal(node, "minimum_order_value"),
                    decimal(node, "maximum_order_value"), integer(node, "default_days_until_due"),
                    decimal(node, "freight_fixed_cost_per_case"), decimal(node, "fee_amount"),
                    integer(node, "allow_order_below_minimum"), timestamp(text(node, "deleted_at"), 0),
                    integer(node, "lead_time_days"), outletId
            });
        }
        insertRows("INSERT INTO supplier (id, name, status, minimum_order_value, maximum_order_value, "
                + "default_days_until_due, freight_fixed_cost_per_case, fee_amount, allow_order_below_minimum, "
                + "deleted_at, lead_time_days, outlet_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", supplierRows);

        // Catalogue: product identity, tax/cost, price and inventory shape mirror the imported store.
        List<Long> productIds = allocateIds("product", root.get("products").size());
        Map<Long, Long> productMap = new HashMap<>();
        List<Object[]> productRows = new ArrayList<>();
        for (int i = 0; i < root.get("products").size(); i++) {
            JsonNode node = root.get("products").get(i);
            long newId = productIds.get(i);
            productMap.put(node.get("id").asLong(), newId);
            productRows.add(new Object[]{
                    newId, outletId, text(node, "name"), text(node, "type"), text(node, "status"),
                    text(node, "description"), mapped(categoryMap, longNode(node, "category_id")),
                    mapped(brandMap, longNode(node, "brand_id")), mapped(familyMap, longNode(node, "family_id")),
                    mapped(supplierMap, longNode(node, "core_supplier_id")),
                    mapped(taxMap, longNode(node, "tax_rate_id")), mapped(taxMap, longNode(node, "cost_tax_rate_id")),
                    decimal(node, "cost"), decimal(node, "case_quantity"), decimal(node, "case_cost"),
                    integer(node, "cost_percentage"), integer(node, "track_inventory"), integer(node, "use_scales"),
                    integer(node, "use_barcode_templates"), integer(node, "use_price_label"),
                    integer(node, "prevent_manual_discounts"), integer(node, "request_quantity"),
                    integer(node, "request_price"), integer(node, "show_shortcuts"), decimal(node, "abv"),
                    integer(node, "volume_ml"), text(node, "region"), text(node, "vintage"),
                    integer(node, "align_family"), integer(node, "temp_product"), null,
                    booleanValue(node, "shopfront_managed")
            });
        }
        insertRows("INSERT INTO product (id, outlet_id, name, type, status, description, category_id, brand_id, "
                + "family_id, core_supplier_id, tax_rate_id, cost_tax_rate_id, cost, case_quantity, case_cost, "
                + "cost_percentage, track_inventory, use_scales, use_barcode_templates, use_price_label, "
                + "prevent_manual_discounts, request_quantity, request_price, show_shortcuts, abv, volume_ml, region, "
                + "vintage, align_family, temp_product, shopfront_catalog_confirmed, shopfront_managed) "
                + "VALUES (?, CAST(? AS BIGINT), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, "
                + "?, ?, ?, ?, ?, ?)", productRows);

        List<Long> priceIds = allocateIds("product_price", root.get("product_prices").size());
        List<Object[]> priceRows = new ArrayList<>();
        for (int i = 0; i < root.get("product_prices").size(); i++) {
            JsonNode node = root.get("product_prices").get(i);
            Long productId = mapped(productMap, longNode(node, "product_id"));
            if (productId == null) continue;
            priceRows.add(new Object[]{
                    priceIds.get(i), productId, null, decimal(node, "quantity"), decimal(node, "price"),
                    decimal(node, "price_ex"), outletId
            });
        }
        insertRows("INSERT INTO product_price (id, product_id, price_set_id, quantity, price, price_ex, outlet_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)", priceRows);

        List<Long> barcodeIds = allocateIds("product_barcode", root.get("product_barcodes").size());
        List<Object[]> barcodeRows = new ArrayList<>();
        for (int i = 0; i < root.get("product_barcodes").size(); i++) {
            JsonNode node = root.get("product_barcodes").get(i);
            Long productId = mapped(productMap, longNode(node, "product_id"));
            if (productId == null) continue;
            barcodeRows.add(new Object[]{
                    barcodeIds.get(i), productId, text(node, "code"), decimal(node, "quantity"),
                    null, decimal(node, "promotion_price"), outletId
            });
        }
        insertRows("INSERT INTO product_barcode (id, product_id, code, quantity, template_id, promotion_price, outlet_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)", barcodeRows);

        List<Object[]> inventoryRows = new ArrayList<>();
        for (JsonNode node : root.get("product_inventory")) {
            Long productId = mapped(productMap, longNode(node, "product_id"));
            if (productId == null) continue;
            inventoryRows.add(new Object[]{
                    productId, outletId, decimal(node, "quantity"), decimal(node, "reorder_level"),
                    decimal(node, "reorder_amount"), decimal(node, "reorder_limit"), decimal(node, "max_quantity"),
                    text(node, "reorder_rounding"), decimal(node, "on_order"), decimal(node, "source_quantity"),
                    now, now
            });
        }
        insertRows("INSERT INTO product_inventory (product_id, outlet_id, quantity, reorder_level, reorder_amount, "
                + "reorder_limit, max_quantity, reorder_rounding, on_order, source_quantity, normalized_at, updated_at) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", inventoryRows);

        List<Long> productSupplierIds = allocateIds("product_supplier", root.get("product_suppliers").size());
        List<Object[]> productSupplierRows = new ArrayList<>();
        for (int i = 0; i < root.get("product_suppliers").size(); i++) {
            JsonNode node = root.get("product_suppliers").get(i);
            Long productId = mapped(productMap, longNode(node, "product_id"));
            Long supplierId = mapped(supplierMap, longNode(node, "supplier_id"));
            if (productId == null || supplierId == null) continue;
            productSupplierRows.add(new Object[]{
                    productSupplierIds.get(i), productId, supplierId, text(node, "code"),
                    integer(node, "minimum_order_quantity"), outletId
            });
        }
        insertRows("INSERT INTO product_supplier (id, product_id, supplier_id, code, minimum_order_quantity, outlet_id) "
                + "VALUES (?, ?, ?, ?, ?, ?)", productSupplierRows);

        List<Object[]> productTagRows = new ArrayList<>();
        for (JsonNode node : root.get("product_tags")) {
            Long productId = mapped(productMap, longNode(node, "product_id"));
            Long tagId = mapped(tagMap, longNode(node, "tag_id"));
            if (productId != null && tagId != null) productTagRows.add(new Object[]{productId, tagId, outletId});
        }
        insertRows("INSERT INTO product_tag (product_id, tag_id, outlet_id) VALUES (?, ?, ?)", productTagRows);

        // Sales: shift the whole captured window so a sample created months later still opens on recent history.
        List<Long> sourceRegisterIds = new ArrayList<>();
        for (JsonNode registerId : root.get("register_ids")) sourceRegisterIds.add(registerId.asLong());
        List<Long> saleIds = allocateIds("sale", root.get("sales").size());
        Map<Long, Long> saleMap = new HashMap<>();
        List<Object[]> saleRows = new ArrayList<>();
        for (int i = 0; i < root.get("sales").size(); i++) {
            JsonNode node = root.get("sales").get(i);
            long newId = saleIds.get(i);
            saleMap.put(node.get("id").asLong(), newId);
            saleRows.add(new Object[]{
                    newId, mappedRegister(node, "register_id", sourceRegisterIds, targetRegisters), ownerId,
                    mapped(customerMap, longNode(node, "customer_id")), text(node, "status"),
                    integer(node, "account_sale"), integer(node, "total_quantity"), decimal(node, "total_cost"),
                    decimal(node, "total_savings"), decimal(node, "total_discount"), decimal(node, "total_tax"),
                    decimal(node, "total_price"), decimal(node, "outstanding"), decimal(node, "cashout"),
                    decimal(node, "total_change"), decimal(node, "total_rounding"), text(node, "discount_amount"),
                    decimal(node, "loyalty_value"), timestamp(text(node, "created_at"), shiftDays),
                    date(node, "business_date", shiftDays), timestamp(text(node, "local_sold_at"), shiftDays),
                    timestamp(text(node, "updated_at"), shiftDays), integer(node, "stock_applied"),
                    "sample_seed", outletId
            });
        }
        insertRows("INSERT INTO sale (id, register_id, user_id, customer_id, status, account_sale, total_quantity, "
                + "total_cost, total_savings, total_discount, total_tax, total_price, outstanding, cashout, total_change, "
                + "total_rounding, discount_amount, loyalty_value, created_at, business_date, local_sold_at, updated_at, "
                + "stock_applied, source_system, outlet_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", saleRows);

        List<Long> saleItemIds = allocateIds("sale_item", root.get("sale_items").size());
        List<Object[]> saleItemRows = new ArrayList<>();
        for (int i = 0; i < root.get("sale_items").size(); i++) {
            JsonNode node = root.get("sale_items").get(i);
            Long saleId = mapped(saleMap, longNode(node, "sale_id"));
            if (saleId == null) continue;
            Long productId = mapped(productMap, longNode(node, "product_id"));
            saleItemRows.add(new Object[]{
                    saleItemIds.get(i), saleId, productId, decimal(node, "quantity"), decimal(node, "case_quantity"),
                    decimal(node, "cost"), decimal(node, "base_price"), decimal(node, "total_price"),
                    decimal(node, "savings"), decimal(node, "tax"), mapped(taxMap, longNode(node, "tax_rate_id")),
                    text(node, "discount_amount"), decimal(node, "loyalty_value"),
                    mapped(new HashMap<>(), null), outletId
            });
        }
        // Resolve self-referencing refund links after ids exist. The source snapshot
        // contains none today, but supporting them keeps the export future-proof.
        Map<Long, Long> saleItemMap = new HashMap<>();
        for (int i = 0; i < root.get("sale_items").size(); i++) {
            saleItemMap.put(root.get("sale_items").get(i).get("id").asLong(), saleItemIds.get(i));
        }
        for (int i = 0; i < root.get("sale_items").size(); i++) {
            saleItemRows.get(i)[13] = mapped(saleItemMap, longNode(root.get("sale_items").get(i), "refund_of_sale_item_id"));
        }
        insertRows("INSERT INTO sale_item (id, sale_id, product_id, quantity, case_quantity, cost, base_price, "
                + "total_price, savings, tax, tax_rate_id, discount_amount, loyalty_value, refund_of_sale_item_id, "
                + "outlet_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", saleItemRows);

        List<Long> paymentIds = allocateIds("sale_payment", root.get("sale_payments").size());
        List<Object[]> paymentRows = new ArrayList<>();
        for (int i = 0; i < root.get("sale_payments").size(); i++) {
            JsonNode node = root.get("sale_payments").get(i);
            Long saleId = mapped(saleMap, longNode(node, "sale_id"));
            if (saleId == null) continue;
            paymentRows.add(new Object[]{
                    paymentIds.get(i), saleId, mapped(paymentMap, longNode(node, "payment_method_id")),
                    text(node, "subtype"), mappedRegister(node, "register_id", sourceRegisterIds, targetRegisters),
                    text(node, "status"), decimal(node, "amount"), decimal(node, "rounding"),
                    decimal(node, "cashout"), timestamp(text(node, "process_time"), shiftDays),
                    timestamp(text(node, "cancelled_at"), shiftDays), outletId
            });
        }
        insertRows("INSERT INTO sale_payment (id, sale_id, payment_method_id, subtype, register_id, status, amount, "
                + "rounding, cashout, process_time, cancelled_at, outlet_id) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)", paymentRows);

        // Newly-created registers were not linked to the snapshot's methods. Link every
        // target register to all active sample payment methods.
        List<Object[]> registerPaymentRows = new ArrayList<>();
        for (Long registerId : targetRegisters) {
            for (JsonNode method : root.get("payment_methods")) {
                if (!method.get("deleted_at").isNull()) continue;
                Long paymentMethodId = mapped(paymentMap, method.get("id").asLong());
                if (paymentMethodId != null) {
                    registerPaymentRows.add(new Object[]{registerId, paymentMethodId, outletId});
                }
            }
        }
        insertRows("INSERT INTO register_payment_method (register_id, payment_method_id, outlet_id) VALUES (?, ?, ?) "
                + "ON CONFLICT (register_id, payment_method_id) DO NOTHING", registerPaymentRows);

        Long defaultTaxId = null;
        for (JsonNode tax : root.get("tax_rates")) {
            if (integer(tax, "is_default") != null && integer(tax, "is_default") == 1) {
                defaultTaxId = mapped(taxMap, tax.get("id").asLong());
                break;
            }
        }
        if (defaultTaxId == null && !taxMap.isEmpty()) defaultTaxId = taxMap.values().iterator().next();
        if (defaultTaxId != null) {
            jdbc.update("UPDATE vendor SET default_tax_rate_id = ? WHERE id = ?", defaultTaxId, vendorId);
        }

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("products", productRows.size());
        counts.put("productPrices", priceRows.size());
        counts.put("productBarcodes", barcodeRows.size());
        counts.put("inventoryRows", inventoryRows.size());
        counts.put("productSuppliers", productSupplierRows.size());
        counts.put("productTags", productTagRows.size());
        counts.put("categories", categoryMap.size());
        counts.put("brands", brandMap.size());
        counts.put("families", familyMap.size());
        counts.put("tags", tagMap.size());
        counts.put("taxRates", taxMap.size());
        counts.put("paymentMethods", paymentMap.size());
        counts.put("customers", customerRows.size());
        counts.put("suppliers", supplierRows.size());
        counts.put("sales", saleRows.size());
        counts.put("saleItems", saleItemRows.size());
        counts.put("salePayments", paymentRows.size());

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("datasetKey", text(root, "dataset_key"));
        stats.put("datasetVersion", text(root, "dataset_version"));
        stats.put("sourceStoreKey", text(root, "source_store_key"));
        stats.put("capturedAt", text(root, "generated_at"));
        stats.put("windowDays", integer(root, "window_days"));
        stats.put("anchorBusinessDate", text(root, "anchor_business_date"));
        stats.put("appliedDateShiftDays", shiftDays);
        stats.put("seededAtLocal", now.toLocalDateTime().toString());
        stats.put("counts", counts);

        String statsJson;
        try {
            statsJson = objectMapper.writeValueAsString(stats);
        } catch (Exception e) {
            throw new IllegalStateException("Could not serialise sample seed summary", e);
        }
        jdbc.update("INSERT INTO tenant_sample_seed (vendor_id, outlet_id, status, dataset_key, dataset_version, "
                        + "source_store_key, seeded_at, seeded_by, stats_json, last_error, updated_at) "
                        + "VALUES (?, ?, 'SEEDED', ?, ?, ?, CURRENT_TIMESTAMP, ?, ?, NULL, CURRENT_TIMESTAMP) "
                        + "ON CONFLICT (vendor_id) DO UPDATE SET outlet_id=EXCLUDED.outlet_id, status='SEEDED', "
                        + "dataset_key=EXCLUDED.dataset_key, dataset_version=EXCLUDED.dataset_version, "
                        + "source_store_key=EXCLUDED.source_store_key, seeded_at=CURRENT_TIMESTAMP, "
                        + "seeded_by=EXCLUDED.seeded_by, stats_json=EXCLUDED.stats_json, last_error=NULL, "
                        + "updated_at=CURRENT_TIMESTAMP",
                vendorId, outletId, text(root, "dataset_key"), text(root, "dataset_version"),
                text(root, "source_store_key"), ownerId, statsJson);
        jdbc.update("UPDATE vendor SET initial_data_mode = 'sample' WHERE id = ?", vendorId);
        return stats;
    }

    private void deleteOutletBusinessData(long vendorId, long outletId) {
        // AI answers, forecasts and decisions are caches derived from the old rows.
        // Remove them with the baseline so the next request recomputes from the
        // freshly seeded history instead of showing stale counts/snapshots.
        jdbc.update("DELETE FROM ai_chat_message WHERE thread_id IN (SELECT id FROM ai_chat_thread WHERE vendor_id = ?)", vendorId);
        jdbc.update("DELETE FROM ai_chat_thread WHERE vendor_id = ?", vendorId);
        for (String table : List.of(
                "ai_command_audit", "ai_command_draft", "ai_decision_audit", "ai_decision_snapshot",
                "ai_forecast_promotion_calendar_snapshot", "ai_forecast_sku_shadow_run", "ai_forecast_snapshot",
                "ai_forecast_stockout_day", "ai_forecast_stockout_source_day", "ai_forecast_store_sales_final",
                "ai_forecast_target_exclusion", "ai_forecast_trading_closure", "ai_gateway_usage",
                "ai_manager_daily_brief_event", "ai_manager_daily_brief", "ai_replenishment_approval",
                "ai_replenishment_draft", "ai_replenishment_mark", "ai_report_audit", "ai_report_snapshot",
                "ai_rpt_customer_sale", "ai_rpt_inventory", "ai_rpt_inventory_cost", "ai_rpt_product",
                "ai_rpt_product_barcode", "ai_rpt_product_core", "ai_rpt_product_count", "ai_rpt_sale_item",
                "ai_sommelier_feedback")) {
            jdbc.update("DELETE FROM " + table + " WHERE outlet_id = ?", outletId);
        }
        // Child rows first. Each table is scoped by outlet_id (the tenant boundary);
        // registers/outlets/users/tax+payment dictionaries are replaced by seedInternal.
        for (String table : List.of(
                // Operational rows a CRUD test or native checkout may have created.
                "register_closure_payment", "register_closure", "register_session",
                "inventory_movement", "inventory_daily_snapshot", "product_cost", "product_cost_observation",
                "sale_cost_normalization", "customer_payment", "eftpos_payment_attempt",
                // Core sample rows and their dictionaries.
                "sale_payment", "sale_item", "sale", "product_tag", "product_supplier",
                "product_inventory", "product_barcode", "product_price", "product", "customer", "supplier", "tag",
                "family", "brand", "category", "customer_group", "register_payment_method", "tax_rate",
                "payment_method")) {
            jdbc.update("DELETE FROM " + table + " WHERE outlet_id = ?", outletId);
        }
    }

    private Snapshot loadSnapshot() {
        try (InputStream raw = new ClassPathResource(SNAPSHOT_RESOURCE).getInputStream();
             GZIPInputStream gzip = new GZIPInputStream(raw)) {
            JsonNode root = objectMapper.readTree(gzip);
            if (root.path("schema_version").asInt(-1) != 1) {
                throw new IllegalStateException("Unsupported sample snapshot schema version");
            }
            String datasetKey = text(root, "dataset_key");
            String datasetVersion = text(root, "dataset_version");
            if (datasetKey == null || datasetVersion == null) {
                throw new IllegalStateException("Sample snapshot is missing its dataset identity");
            }
            return new Snapshot(root, datasetKey, datasetVersion);
        } catch (IOException e) {
            throw new IllegalStateException("Could not load the bundled sample snapshot", e);
        }
    }

    private void recordFailureRow(long vendorId, long outletId, Snapshot snapshot, String error) {
        // Called only outside a transaction. The SQL upsert is deliberately best-effort.
        String trimmed = error == null ? "Sample data seed failed" : error.substring(0, Math.min(error.length(), 800));
        jdbc.update("INSERT INTO tenant_sample_seed (vendor_id, outlet_id, status, dataset_key, dataset_version, "
                        + "source_store_key, seeded_at, seeded_by, stats_json, last_error, updated_at) "
                        + "VALUES (?, ?, 'FAILED', ?, ?, ?, NULL, NULL, NULL, ?, CURRENT_TIMESTAMP) "
                        + "ON CONFLICT (vendor_id) DO UPDATE SET outlet_id=EXCLUDED.outlet_id, status='FAILED', "
                        + "dataset_key=EXCLUDED.dataset_key, dataset_version=EXCLUDED.dataset_version, "
                        + "source_store_key=EXCLUDED.source_store_key, seeded_at=NULL, stats_json=NULL, "
                        + "last_error=EXCLUDED.last_error, updated_at=CURRENT_TIMESTAMP",
                vendorId, outletId, snapshot.datasetKey(), snapshot.datasetVersion(),
                text(snapshot.root(), "source_store_key"), trimmed);
        jdbc.update("UPDATE vendor SET initial_data_mode = 'sample' WHERE id = ?", vendorId);
    }

    /** Public wrapper for recording an initial seed failure after rollback. */
    public void recordFailure(long vendorId, long outletId, String error) {
        Snapshot snapshot = loadSnapshot();
        recordFailureRow(vendorId, outletId, snapshot, error);
        }

    @FunctionalInterface
    private interface RowBuilder {
        void build(JsonNode node, long newId, List<Object[]> rows);
    }

    private Map<Long, Long> insertDictionaries(String table, String sql, JsonNode sourceRows, RowBuilder builder) {
        List<Long> ids = allocateIds(table, sourceRows.size());
        Map<Long, Long> mapping = new HashMap<>();
        List<Object[]> rows = new ArrayList<>();
        for (int i = 0; i < sourceRows.size(); i++) {
            JsonNode node = sourceRows.get(i);
            long sourceId = node.get("id").asLong();
            mapping.put(sourceId, ids.get(i));
            builder.build(node, ids.get(i), rows);
        }
        insertRows(sql, rows);
        return mapping;
    }

    private List<Long> allocateIds(String table, int count) {
        if (count <= 0) return List.of();
        return jdbc.queryForList(
                "SELECT nextval(pg_get_serial_sequence(?, 'id')::regclass) FROM generate_series(1, ?)",
                Long.class, table, count);
    }

    /**
     * Bulk-load with PostgreSQL COPY inside the current seed transaction.
     * The database is remote: JDBC executeBatch and even thousands of bound
     * parameters were minutes for one tenant. COPY sends the parsed snapshot as
     * one stream per table and keeps signup seeding to seconds. ON CONFLICT is
     * only needed for the tiny register/payment join and uses a multi-row INSERT.
     */
    private void insertRows(String sql, List<Object[]> rows) {
        if (rows.isEmpty()) return;
        if (sql.contains(" ON CONFLICT ")) {
            insertRowsWithParameters(sql, rows);
            return;
        }
        int into = sql.indexOf("INSERT INTO ");
        int values = sql.indexOf(" VALUES ");
        if (into < 0 || values < 0) {
            throw new IllegalStateException("Seed INSERT must use INSERT INTO ... VALUES");
        }
        String tableAndColumns = sql.substring(into + "INSERT INTO ".length(), values).trim();
        String copySql = "COPY " + tableAndColumns + " FROM STDIN";
        int columns = rows.getFirst().length;
        StringBuilder data = new StringBuilder(rows.size() * 96);
        for (Object[] row : rows) {
            if (row.length != columns) {
                throw new IllegalStateException("Seed row has " + row.length + " values; expected " + columns);
            }
            for (int i = 0; i < row.length; i++) {
                if (i > 0) data.append('\t');
                Object value = row[i];
                if (value == null) {
                    data.append("\\N");
                } else {
                    appendCopyText(data, String.valueOf(value));
                }
            }
            data.append('\n');
        }
        byte[] payload = data.toString().getBytes(StandardCharsets.UTF_8);
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            try {
                CopyManager copyManager = connection.unwrap(PGConnection.class).getCopyAPI();
                long copied = copyManager.copyIn(copySql, new ByteArrayInputStream(payload));
                if (copied != rows.size()) {
                    throw new SQLException("COPY into " + tableAndColumns + " wrote " + copied + " rows, expected " + rows.size());
                }
                return null;
            } catch (IOException e) {
                throw new SQLException("Could not stream seed COPY into " + tableAndColumns, e);
            }
        });
    }

    private static void appendCopyText(StringBuilder out, String value) {
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '\\' -> out.append("\\\\");
                case '\t' -> out.append("\\t");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                default -> out.append(ch);
            }
        }
    }

    private void insertRowsWithParameters(String sql, List<Object[]> rows) {
        String suffix = "";
        String base = sql.trim();
        int conflict = base.indexOf(" ON CONFLICT ");
        if (conflict >= 0) {
            suffix = base.substring(conflict);
            base = base.substring(0, conflict);
        }
        int values = base.indexOf("VALUES");
        if (values < 0) throw new IllegalStateException("INSERT without VALUES cannot be multi-row inserted");
        String prefix = base.substring(0, values + "VALUES".length()).trim() + " ";
        String tuple = base.substring(values + "VALUES".length()).trim();
        int placeholders = 0;
        for (int i = 0; i < tuple.length(); i++) if (tuple.charAt(i) == '?') placeholders++;
        int columns = rows.getFirst().length;
        if (columns != placeholders || placeholders == 0) {
            throw new IllegalStateException("INSERT placeholder/column mismatch (" + placeholders + " vs " + columns + "): "
                    + base.substring(0, Math.min(base.length(), 90)));
        }
        // Keep the HTTP bind message comfortably below PostgreSQL's 65,535-parameter cap.
        int chunkRows = Math.max(1, Math.min(BATCH_SIZE, 30_000 / placeholders));
        String tuples = String.join(",", java.util.Collections.nCopies(chunkRows, tuple));
        for (int from = 0; from < rows.size(); from += chunkRows) {
            int size = Math.min(chunkRows, rows.size() - from);
            String chunkSql = size == chunkRows
                    ? prefix + tuples + suffix
                    : prefix + String.join(",", java.util.Collections.nCopies(size, tuple)) + suffix;
            Object[] args = new Object[size * placeholders];
            int at = 0;
            for (int row = from; row < from + size; row++) {
                Object[] source = rows.get(row);
                if (source.length != placeholders) {
                    throw new IllegalStateException("Seed row has " + source.length + " values; expected " + placeholders);
                }
                System.arraycopy(source, 0, args, at, placeholders);
                at += placeholders;
            }
            jdbc.update(chunkSql, args);
        }
    }

    private static Long mapped(Map<Long, Long> mapping, Long sourceId) {
        return sourceId == null ? null : mapping.get(sourceId);
    }

    private Long mappedRegister(JsonNode node, String field, List<Long> sourceRegisters, List<Long> targetRegisters) {
        Long sourceId = longNode(node, field);
        if (sourceId == null) return null;
        int index = sourceRegisters.indexOf(sourceId);
        if (index < 0) index = 0;
        return targetRegisters.get(index % targetRegisters.size());
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return null;
        return value.asText();
    }

    private static Long longNode(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.asText().isBlank()) return null;
        try {
            return Long.parseLong(value.asText());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Integer integer(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.asText().isBlank()) return 0;
        try {
            if (value.isNumber()) return value.intValue();
            return new BigDecimal(value.asText()).intValue();
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Boolean booleanValue(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) return null;
        if (value.isBoolean()) return value.asBoolean();
        return "1".equals(value.asText()) || "true".equalsIgnoreCase(value.asText());
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.asText().isBlank()) return null;
        try {
            return new BigDecimal(value.asText());
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Invalid decimal in sample snapshot field " + field, e);
        }
    }

    private static Timestamp timestamp(String raw, long shiftDays) {
        if (raw == null) return null;
        return Timestamp.valueOf(LocalDateTime.parse(raw).plusDays(shiftDays));
    }

    private static Date date(JsonNode node, String field, long shiftDays) {
        String raw = text(node, field);
        return raw == null ? null : Date.valueOf(LocalDate.parse(raw).plusDays(shiftDays));
    }

    private record Snapshot(JsonNode root, String datasetKey, String datasetVersion) {
    }
}
