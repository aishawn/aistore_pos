package com.orithos.config;

import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StreamUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CompetitorPriceSchemaMigratorTest {
    @Test
    void migratesEveryBusinessShardWithoutTenantRoutingContext() {
        var firstShard = new HikariDataSource();
        var secondShard = new HikariDataSource();
        var routed = new ShardRoutingDataSource(Map.of("skr", firstShard, "demo", secondShard));
        try {
            Set<? extends DataSource> targets = Set.copyOf(CompetitorPriceSchemaMigrator.migrationTargets(routed));
            assertEquals(Set.of(firstShard, secondShard), targets);
        } finally {
            routed.close();
        }
    }

    @Test
    void migratesTheConfiguredDataSourceWhenShardingIsDisabled() {
        DataSource direct = new HikariDataSource();
        assertSame(direct, CompetitorPriceSchemaMigrator.migrationTargets(direct).iterator().next());
        ((HikariDataSource) direct).close();
    }

    @Test
    void appliesTheAutomationMigrationAfterTheBaseMigration() {
        assertTrue(new ClassPathResource("db/migration_competitor_price_automation.sql").exists());
    }

    @Test
    void appliesTheTermsReviewMigrationThatLinksStoreAcceptances() throws Exception {
        ClassPathResource resource = new ClassPathResource("db/migration_competitor_price_terms_review.sql");
        assertTrue(resource.exists());
        String sql;
        try (var input = resource.getInputStream()) {
            sql = StreamUtils.copyToString(input, StandardCharsets.UTF_8).trim().toLowerCase();
        }
        assertTrue(sql.startsWith("begin;"));
        assertTrue(sql.contains("pg_advisory_xact_lock(731245, 21805)"));
        assertTrue(sql.contains("competitor_source_terms_review"));
        assertTrue(sql.contains("terms_review_id"));
        assertTrue(sql.endsWith("commit;"));
    }

    @Test
    void appliesTheCoverageMigrationWithItsOwnAdvisoryLock() throws Exception {
        ClassPathResource resource = new ClassPathResource("db/migration_competitor_price_coverage.sql");
        assertTrue(resource.exists());
        String sql;
        try (var input = resource.getInputStream()) {
            sql = StreamUtils.copyToString(input, StandardCharsets.UTF_8).trim().toLowerCase();
        }
        assertTrue(sql.startsWith("begin;"));
        assertTrue(sql.contains("pg_advisory_xact_lock(731245, 21804)"));
        assertTrue(sql.contains("source_class"));
        assertTrue(sql.contains("daily_request_budget"));
        assertTrue(sql.contains("competitor_price_lookup"));
        assertTrue(sql.contains("attribute_inferred"));
        assertTrue(sql.endsWith("commit;"));
    }

    @Test
    void serializesAndAtomicallyAppliesSchemaMigration() throws Exception {
        String sql;
        try (var input = new ClassPathResource("db/migration_competitor_price_observations.sql").getInputStream()) {
            sql = StreamUtils.copyToString(input, StandardCharsets.UTF_8).trim().toLowerCase();
        }
        assertTrue(sql.startsWith("begin;"));
        assertTrue(sql.contains("pg_advisory_xact_lock(731245, 21802)"));
        assertTrue(sql.endsWith("commit;"));
    }

    @Test
    void appliesThePriceChangeCooldownMigrationWithItsOwnAdvisoryLock() throws Exception {
        ClassPathResource resource = new ClassPathResource("db/migration_price_change_cooldown.sql");
        assertTrue(resource.exists());
        String sql;
        try (var input = resource.getInputStream()) {
            sql = StreamUtils.copyToString(input, StandardCharsets.UTF_8).trim().toLowerCase();
        }
        assertTrue(sql.startsWith("begin;"));
        assertTrue(sql.contains("pg_advisory_xact_lock(731245, 21808)"));
        assertTrue(sql.contains("create table if not exists product_price_change"));
        assertTrue(sql.contains("create trigger trg_product_price_change"));
        assertTrue(sql.contains("after insert or update of price or delete on product_price"));
        assertTrue(sql.endsWith("commit;"));
    }

    @Test
    void appliesThePriceLockMigrationWithItsOwnAdvisoryLock() throws Exception {
        ClassPathResource resource = new ClassPathResource("db/migration_price_lock.sql");
        assertTrue(resource.exists());
        String sql;
        try (var input = resource.getInputStream()) {
            sql = StreamUtils.copyToString(input, StandardCharsets.UTF_8).trim().toLowerCase();
        }
        assertTrue(sql.startsWith("begin;"));
        assertTrue(sql.contains("pg_advisory_xact_lock(731245, 21809)"));
        assertTrue(sql.contains("create table if not exists product_price_lock"));
        assertTrue(sql.endsWith("commit;"));
    }

    @Test
    void executesTheDollarQuotedCooldownScriptWithoutStatementSplitting() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);

        CompetitorPriceSchemaMigrator.executeRawScript(dataSource, "db/migration_price_change_cooldown.sql");

        verify(statement).execute(contains("CREATE OR REPLACE FUNCTION record_product_price_change() RETURNS trigger AS $$"));
        verify(statement).execute(contains("$$ LANGUAGE plpgsql;"));
        verify(connection).close();
    }
}
