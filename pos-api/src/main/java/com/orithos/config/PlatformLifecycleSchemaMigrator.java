package com.orithos.config;

import com.orithos.tenant.TenantProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.DatabasePopulatorUtils;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

/** Applies platform tenant lifecycle tables to existing installations. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class PlatformLifecycleSchemaMigrator implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(PlatformLifecycleSchemaMigrator.class);
    private final DataSource dataSource;
    private final TenantProperties tenantProperties;

    public PlatformLifecycleSchemaMigrator(DataSource dataSource, TenantProperties tenantProperties) {
        this.dataSource = dataSource;
        this.tenantProperties = tenantProperties;
    }

    @Override
    public void run(String... args) {
        try {
            if (!tableExists("platform_admin_audit")) {
                apply("db/migration_platform_admin_audit.sql");
            }
            if (!tableExists("platform_operator")) {
                apply("db/migration_platform_operators.sql");
                seedLegacyPlatformOperators();
            }
            if (!tableExists("platform_data_operation")) {
                apply("db/migration_platform_data_lifecycle.sql");
            }
            if (!tableExists("platform_alert")) {
                apply("db/migration_platform_alerts.sql");
            }
            ensureAlertFingerprintIndex();
            if (!tableExists("platform_failure_event")) {
                apply("db/migration_platform_failure_events.sql");
            }
            if (!tableExists("tenant_provision_attempt") || !tableExists("tenant_provision_attempt_step")) {
                apply("db/migration_tenant_provision_attempts.sql");
            }
        } catch (Exception error) {
            // Startup remains available; the next restart retries the idempotent migrations.
            log.warn("Skipped platform lifecycle schema migration: {}", error.getMessage());
        }
    }

    /**
     * Preserve access for the people who already had platform access, then stop deriving
     * platform authority from store-admin status. Later operator-store admins are not seeded.
     */
    private void seedLegacyPlatformOperators() throws Exception {
        String sql = """
                INSERT INTO platform_operator (user_id, role)
                SELECT u.id, 'OWNER'
                FROM app_user u
                JOIN vendor v ON v.id = u.vendor_id
                WHERE LOWER(v.subdomain) = LOWER(?)
                  AND u.is_admin = 1
                  AND u.deleted_at IS NULL
                ON CONFLICT (user_id) DO NOTHING
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, tenantProperties.platformOperatorSlugNormalized());
            int seeded = statement.executeUpdate();
            log.info("Seeded {} legacy platform operator(s) as OWNER.", seeded);
        }
    }

    private void apply(String script) {
        log.info("Applying {}...", script);
        ResourceDatabasePopulator populator = new ResourceDatabasePopulator();
        populator.setSeparator(";");
        populator.addScript(new ClassPathResource(script));
        DatabasePopulatorUtils.execute(populator, dataSource);
        log.info("Applied {}.", script);
    }

    private boolean tableExists(String table) throws Exception {
        String sql = """
                SELECT COUNT(*) FROM information_schema.TABLES
                WHERE TABLE_SCHEMA = current_schema() AND TABLE_NAME = ?
                """;
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setString(1, table);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() && result.getInt(1) > 0;
            }
        }
    }

    private void ensureAlertFingerprintIndex() throws Exception {
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement("""
                     SELECT COUNT(*) FROM (
                       SELECT fingerprint FROM platform_alert GROUP BY fingerprint HAVING COUNT(*) > 1
                     ) duplicates
                     """);
             ResultSet result = statement.executeQuery()) {
            if (result.next() && result.getLong(1) > 0) {
                log.warn("Skipped platform alert fingerprint index: duplicate fingerprints exist count={}", result.getLong(1));
                return;
            }
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "CREATE UNIQUE INDEX IF NOT EXISTS uq_platform_alert_fingerprint ON platform_alert (fingerprint)")) {
            statement.execute();
        }
    }
}
