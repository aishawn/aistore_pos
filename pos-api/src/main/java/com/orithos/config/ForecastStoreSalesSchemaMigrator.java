package com.orithos.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Store-sales forecast inputs that are data rather than model code.
 *
 * <p>{@code ai_forecast_target_exclusion} keeps identified non-merchandise
 * ledger products out of the retail-sales target without changing the raw
 * accounting ledger. {@code ai_forecast_public_holiday} is the versioned VIC
 * holiday input for the seasonal forecast; seeding is idempotent and never
 * deletes local additions.</p>
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 28)
public class ForecastStoreSalesSchemaMigrator implements CommandLineRunner {
    private final JdbcTemplate jdbc;

    public ForecastStoreSalesSchemaMigrator(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void run(String... args) {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_target_exclusion (
                    outlet_id BIGINT NOT NULL,
                    product_id BIGINT NOT NULL,
                    reason VARCHAR(240) NOT NULL,
                    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    PRIMARY KEY (outlet_id, product_id)
                )
                """);
        jdbc.execute("""
                INSERT INTO ai_forecast_target_exclusion (outlet_id, product_id, reason)
                SELECT v.outlet_id, p.id, v.reason
                FROM (VALUES
                    (205, 'RENT', 'Non-merchandise: rent receipt'),
                    (205, 'COUNCIL RATES', 'Non-merchandise: council rates receipt'),
                    (205, 'CHAMPION', 'Suspected non-merchandise accounting item; zero cost in ACCESS category'),
                    (205, 'CREDIT', 'Non-merchandise: account credit'),
                    (205, 'gift card', 'Gift-card sale is a liability, not retail revenue')
                ) AS v(outlet_id, product_name, reason)
                JOIN product p ON p.outlet_id = v.outlet_id AND p.name = v.product_name
                ON CONFLICT (outlet_id, product_id) DO NOTHING
                """);
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS ai_forecast_public_holiday (
                    jurisdiction VARCHAR(16) NOT NULL,
                    calendar_date DATE NOT NULL,
                    holiday_type VARCHAR(64) NOT NULL,
                    display_name VARCHAR(160) NOT NULL,
                    source VARCHAR(80) NOT NULL DEFAULT 'holidays-au-vic',
                    PRIMARY KEY (jurisdiction, calendar_date, holiday_type)
                )
                """);
        jdbc.execute("""
                INSERT INTO ai_forecast_public_holiday
                    (jurisdiction, calendar_date, holiday_type, display_name, source)
                VALUES
                    ('VIC', DATE '2024-01-01', 'new_year', 'New Year''s Day', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-01-26', 'australia_day', 'Australia Day', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-03-11', 'labour_day', 'Labour Day', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-03-29', 'good_friday', 'Good Friday', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-03-30', 'easter_saturday', 'Easter Saturday', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-03-31', 'easter_sunday', 'Easter Sunday', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-04-01', 'easter_monday', 'Easter Monday', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-04-25', 'anzac_day', 'ANZAC Day', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-06-10', 'kings_birthday', 'King''s Birthday', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-09-27', 'afl_grand_final_friday', 'Friday before the AFL Grand Final', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-11-05', 'melbourne_cup', 'Melbourne Cup Day', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-12-25', 'christmas', 'Christmas Day', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2024-12-26', 'boxing_day', 'Boxing Day', 'holidays-au-vic-2024'),
                    ('VIC', DATE '2025-01-01', 'new_year', 'New Year''s Day', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-01-27', 'australia_day', 'Australia Day', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-03-10', 'labour_day', 'Labour Day', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-04-18', 'good_friday', 'Good Friday', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-04-19', 'easter_saturday', 'Easter Saturday', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-04-20', 'easter_sunday', 'Easter Sunday', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-04-21', 'easter_monday', 'Easter Monday', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-04-25', 'anzac_day', 'ANZAC Day', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-06-09', 'kings_birthday', 'King''s Birthday', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-09-26', 'afl_grand_final_friday', 'Friday before the AFL Grand Final', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-11-04', 'melbourne_cup', 'Melbourne Cup Day', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-12-25', 'christmas', 'Christmas Day', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2025-12-26', 'boxing_day', 'Boxing Day', 'holidays-au-vic-2025'),
                    ('VIC', DATE '2026-01-01', 'new_year', 'New Year''s Day', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-01-26', 'australia_day', 'Australia Day', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-03-09', 'labour_day', 'Labour Day', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-04-03', 'good_friday', 'Good Friday', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-04-04', 'easter_saturday', 'Easter Saturday', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-04-05', 'easter_sunday', 'Easter Sunday', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-04-06', 'easter_monday', 'Easter Monday', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-04-25', 'anzac_day', 'ANZAC Day', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-06-08', 'kings_birthday', 'King''s Birthday', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-09-25', 'afl_grand_final_friday', 'Friday before the AFL Grand Final', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-11-03', 'melbourne_cup', 'Melbourne Cup Day', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-12-25', 'christmas', 'Christmas Day', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-12-26', 'boxing_day', 'Boxing Day', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2026-12-28', 'boxing_day', 'Boxing Day (observed)', 'holidays-au-vic-2026'),
                    ('VIC', DATE '2027-01-01', 'new_year', 'New Year''s Day', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-01-26', 'australia_day', 'Australia Day', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-03-08', 'labour_day', 'Labour Day', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-03-26', 'good_friday', 'Good Friday', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-03-27', 'easter_saturday', 'Easter Saturday', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-03-28', 'easter_sunday', 'Easter Sunday', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-03-29', 'easter_monday', 'Easter Monday', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-04-25', 'anzac_day', 'ANZAC Day', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-06-14', 'kings_birthday', 'King''s Birthday', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-09-24', 'afl_grand_final_friday', 'Friday before the AFL Grand Final (provisional)', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-11-02', 'melbourne_cup', 'Melbourne Cup Day', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-12-25', 'christmas', 'Christmas Day', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-12-26', 'boxing_day', 'Boxing Day', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-12-27', 'christmas', 'Christmas Day (observed)', 'holidays-au-vic-2027'),
                    ('VIC', DATE '2027-12-28', 'boxing_day', 'Boxing Day (observed)', 'holidays-au-vic-2027')
                ON CONFLICT (jurisdiction, calendar_date, holiday_type) DO NOTHING
                """);
    }
}
