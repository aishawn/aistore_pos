package com.orithos.config;

import com.orithos.modules.ai.report.AiReportTenantProvisioner;
import com.orithos.modules.ai.report.AiReportTenantSchema;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;

/**
 * Widens the purchase cost columns to NUMERIC(20,8).
 *
 * <p>PostgreSQL refuses {@code ALTER COLUMN TYPE} while a view references the column. The AI report
 * tenant views {@code ai_rpt_purchase_order} / {@code ai_rpt_purchase_order_item} select
 * {@code total_cost}, so the legacy upgrade path drops them, runs the ALTER, and lets the
 * provisioner recreate them. Once the columns already have the target precision the ALTER is
 * skipped entirely, so a normal restart never fights the views created at runtime.</p>
 */
@Component
@Order(32)
public class PurchaseOrderSourcePrecisionSchemaMigrator implements CommandLineRunner {
    private static final Logger log = LoggerFactory.getLogger(PurchaseOrderSourcePrecisionSchemaMigrator.class);

    private static final String[][] PRECISE_COLUMNS = {
            {"purchase_order", "total_cost"},
            {"purchase_order", "expected_total"},
            {"order_product", "base_cost"},
            {"order_product", "ordered_cost"},
            {"order_product", "fees"},
            {"order_product", "freight"},
            {"order_product", "rebate"},
    };

    private final DataSource dataSource;
    private final AiReportTenantProvisioner provisioner;

    public PurchaseOrderSourcePrecisionSchemaMigrator(DataSource dataSource, AiReportTenantProvisioner provisioner) {
        this.dataSource = dataSource;
        this.provisioner = provisioner;
    }

    @Override
    public void run(String... args) {
        if (columnsAlreadyPrecise()) {
            return;
        }
        List<Long> outletIds = provisioner.listOutletIds();
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            for (Long outletId : outletIds) {
                String schema = AiReportTenantSchema.schemaName(outletId);
                st.execute("DROP VIEW IF EXISTS \"" + schema + "\".\"ai_rpt_purchase_order\"");
                st.execute("DROP VIEW IF EXISTS \"" + schema + "\".\"ai_rpt_purchase_order_item\"");
            }
        } catch (Exception e) {
            log.warn("Could not drop AI report purchase views before column precision migration: {}",
                    e.getClass().getSimpleName());
        }
        var populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/migration_purchase_order_source_precision.sql"));
        populator.setContinueOnError(false);
        DatabasePopulatorUtils.execute(populator, dataSource);
        for (Long outletId : outletIds) {
            try {
                provisioner.ensureOutlet(outletId);
            } catch (Exception e) {
                log.warn("Could not re-provision AI report schema after column precision migration: outlet={} type={}",
                        outletId, e.getClass().getSimpleName());
            }
        }
    }

    private boolean columnsAlreadyPrecise() {
        String sql = "SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = 'public' AND table_name = ? AND column_name = ? "
                + "AND data_type = 'numeric' AND numeric_precision = 20 AND numeric_scale = 8";
        try (Connection c = dataSource.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (String[] column : PRECISE_COLUMNS) {
                ps.setString(1, column[0]);
                ps.setString(2, column[1]);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next() || rs.getInt(1) != 1) {
                        return false;
                    }
                }
            }
            return true;
        } catch (Exception e) {
            log.warn("Could not inspect purchase cost column precision; running migration: {}",
                    e.getClass().getSimpleName());
            return false;
        }
    }
}
