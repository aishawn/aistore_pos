package com.orithos.modules.ai.report;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Creates {@code orithos_o{outletId}} schemas, views hardcoded to that outlet,
 * and a PostgreSQL RO role that can SELECT only those views.
 */
@Component
public class AiReportTenantProvisioner {

    private static final Logger log = LoggerFactory.getLogger(AiReportTenantProvisioner.class);
    static final String[] VIEWS = {
            "ai_rpt_sale_item", "ai_rpt_product", "ai_rpt_product_count", "ai_rpt_product_core",
            "ai_rpt_product_barcode",
            "ai_rpt_inventory", "ai_rpt_inventory_cost", "ai_rpt_customer_sale"
    };

    static final Map<String, String> VIEW_COLUMNS = Map.of(
            "ai_rpt_sale_item", "id, outlet_id, sold_at, product_id, qty, amount, customer_id, sale_id, business_date",
            "ai_rpt_product", "id, outlet_id, name, status, category_id, category_name, list_price, barcode, sale_quantity",
            "ai_rpt_product_count", "id, outlet_id, status, name",
            "ai_rpt_product_core", "id, outlet_id, name, status",
            "ai_rpt_product_barcode", "product_id, outlet_id, code",
            "ai_rpt_inventory", "product_id, outlet_id, quantity, reorder_level, on_order, updated_at",
            "ai_rpt_inventory_cost", "product_id, outlet_id, cost, case_cost, case_quantity",
            "ai_rpt_customer_sale", "sale_id, outlet_id, sold_at, customer_id, amount, business_date"
    );

    /**
     * Purchase views are built directly from the ledger's purchase tables for one outlet.
     * The AI report read-only role is granted SELECT only on the ai_rpt_* views in its
     * tenant schema, never on the base purchase tables, so the purchase answers must read
     * these outlet-hardcoded views instead of joining purchase_order directly.
     *
     * <p>The purchase-order view repeats the Orders page visibility rules from
     * {@code OrderMapper.xml} ({@code filters}): tenant outlet must be live and a
     * pre-mapping Shopfront RECEIVED duplicate is hidden when a canonical mapped order
     * with the same source reference exists, so AI counts/lists never include rows the
     * page hides.</p>
     */
    static final Map<String, String> PURCHASE_VIEW_SQL = Map.of(
            "ai_rpt_purchase_order", """
                    SELECT po.id, po.outlet_id, po.order_date, po.status, po.type, po.from_id,
                           COALESCE(s.name, '') AS supplier_name, po.line_count, po.total_cost
                    FROM "public"."purchase_order" po
                    JOIN "public"."outlet" tenant_outlet ON tenant_outlet.id = po.outlet_id
                        AND tenant_outlet.vendor_id = (
                            SELECT vendor_id FROM "public"."outlet" WHERE id = %1$d
                        )
                        AND tenant_outlet.deleted_at IS NULL
                    LEFT JOIN "public"."supplier" s ON s.id = po.from_id AND s.outlet_id = po.outlet_id
                    WHERE po.outlet_id = %1$d
                      AND NOT EXISTS (
                          SELECT 1
                          FROM "public"."shopfront_purchase_order_business_mapping" mapped
                          JOIN "public"."purchase_order" canonical ON canonical.id = mapped.purchase_order_id
                              AND canonical.outlet_id = mapped.outlet_id
                              AND canonical.type = 'ORDER' AND canonical.entered_as = 'SHOPFRONT'
                          WHERE po.type = 'ORDER' AND po.entered_as = 'SHOPFRONT' AND po.status = 'RECEIVED'
                            AND mapped.outlet_id = po.outlet_id AND mapped.source_id = po.reference
                            AND canonical.id <> po.id
                            AND NOT EXISTS (
                                SELECT 1 FROM "public"."shopfront_purchase_order_business_mapping" own
                                WHERE own.outlet_id = po.outlet_id AND own.purchase_order_id = po.id
                            )
                            AND NOT EXISTS (
                                SELECT 1 FROM "public"."purchase_receipt" receipt
                                WHERE receipt.vendor_id = tenant_outlet.vendor_id
                                  AND receipt.outlet_id = po.outlet_id AND receipt.order_id = po.id
                            )
                            AND NOT EXISTS (
                                SELECT 1 FROM "public"."purchase_order" merged
                                WHERE merged.outlet_id = po.outlet_id AND merged.merged_into_id = po.id
                            )
                      )""",
            "ai_rpt_purchase_order_item", """
                    SELECT op.order_id, op.outlet_id, op.product_id, op.supplier_code,
                           op.ordered_quantity, op.received_quantity
                    FROM "public"."order_product" op
                    WHERE op.outlet_id = %1$d"""
    );

    private final DataSource adminDataSource;
    private final AiReportProperties props;

    public AiReportTenantProvisioner(DataSource adminDataSource, AiReportProperties props) {
        this.adminDataSource = adminDataSource;
        this.props = props;
    }

    public void ensureOutlet(long outletId) {
        AiReportTenantSchema.requireOutletId(outletId);
        provision(outletId);
    }

    public boolean shouldProvisionAllOnStartup() {
        return props.isProvisionAllOnStartup();
    }

    public List<Long> listOutletIds() {
        List<Long> ids = new ArrayList<>();
        String sql = "SELECT id FROM outlet WHERE deleted_at IS NULL";
        try (Connection c = adminDataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long id = rs.getLong(1);
                if (id > 0) {
                    ids.add(id);
                }
            }
        } catch (Exception e) {
            log.warn("Could not list outlets for AI report schemas type={}", e.getClass().getSimpleName());
        }
        return ids;
    }

    private void provision(long outletId) {
        if (props.getPassword() == null || props.getPassword().isBlank()) {
            throw new IllegalStateException(
                    "AI_REPORT_RO_PASSWORD must be configured before provisioning AI report access");
        }
        String schema = AiReportTenantSchema.schemaName(outletId);
        String user = AiReportTenantSchema.username(props.getUsername(), outletId);
        String pass = escapeSqlString(props.getPassword());
        try (Connection c = adminDataSource.getConnection(); Statement st = c.createStatement()) {
            String primary = "public";
            st.execute("CREATE SCHEMA IF NOT EXISTS \"" + schema + "\"");
            for (String view : VIEWS) {
                String cols = VIEW_COLUMNS.get(view);
                st.execute("CREATE OR REPLACE VIEW \"" + schema + "\".\"" + view + "\" AS SELECT " + cols
                        + " FROM \"" + primary + "\".\"" + view + "\" WHERE outlet_id = " + outletId);
            }
            for (Map.Entry<String, String> entry : PURCHASE_VIEW_SQL.entrySet()) {
                st.execute("CREATE OR REPLACE VIEW \"" + schema + "\".\"" + entry.getKey() + "\" AS "
                        + entry.getValue().formatted(outletId));
            }
            ensureRole(st, user, pass);
            st.execute("GRANT USAGE ON SCHEMA \"" + schema + "\" TO \"" + user + "\"");
            for (String view : VIEWS) {
                st.execute("GRANT SELECT ON \"" + schema + "\".\"" + view + "\" TO \"" + user + "\"");
            }
            for (String view : PURCHASE_VIEW_SQL.keySet()) {
                st.execute("GRANT SELECT ON \"" + schema + "\".\"" + view + "\" TO \"" + user + "\"");
            }
            log.info("Ensured AI report tenant schema {} user={}", schema, user);
        } catch (SqlGuardException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Could not provision AI report schema for outlet " + outletId
                    + " type=" + e.getClass().getSimpleName());
        }
    }

    private static void ensureRole(Statement st, String user, String pass) throws Exception {
        try {
            st.execute("CREATE ROLE \"" + user + "\" LOGIN PASSWORD '" + pass + "'");
        } catch (Exception ignored) {
            st.execute("ALTER ROLE \"" + user + "\" LOGIN PASSWORD '" + pass + "'");
        }
    }

    static String escapeSqlString(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.replace("\\", "\\\\").replace("'", "''");
    }
}
