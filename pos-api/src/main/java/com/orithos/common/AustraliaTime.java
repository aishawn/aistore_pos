package com.orithos.common;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;

/**
 * Civil clock fallback for the Orithos pilot stores. The pilot store is
 * Cellarbrations at St Kilda Road (Melbourne), and {@code company.timezone}
 * is the authoritative per-vendor setting; this constant is only the fallback
 * used where no vendor scope is available. Do not treat "Adelaide" references
 * in older notes, comments or the crawler as current.
 */
public final class AustraliaTime {

    public static final ZoneId ZONE = ZoneId.of("Australia/Melbourne");

    private AustraliaTime() {
    }

    public static LocalDate today() {
        return LocalDate.now(ZONE);
    }

    public static LocalDateTime localNow() {
        return LocalDateTime.now(ZONE);
    }

    /** Business date of an instant in {@link #ZONE} (AEST/AEDT). */
    public static LocalDate businessDate(Instant instant) {
        return instant.atZone(ZONE).toLocalDate();
    }

    /**
     * {@code utcWall} is a DATETIME stored as UTC (JDBC {@code serverTimezone=UTC}).
     * Returns the matching Australia/Melbourne civil date and wall time.
     */
    public static ZonedDateTime fromUtcWall(LocalDateTime utcWall) {
        return utcWall.atZone(java.time.ZoneOffset.UTC).withZoneSameInstant(ZONE);
    }
}
