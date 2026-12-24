package com.orithos.tenant;

import com.orithos.common.BusinessException;

import java.util.Locale;

/**
 * How a newly provisioned POS store obtains its starting data.
 *
 * <p>This is separate from the legacy boolean {@code dummyData} flag. The
 * boolean remains accepted for older clients; new clients send this value.</p>
 */
public enum TenantInitialDataMode {
    /** Seed a prepared, anonymous snapshot derived from one real Orithos store. */
    SAMPLE("sample"),
    /** Create an empty working store and take the owner to guided data import. */
    IMPORT("import"),
    /** Create an empty store with defaults only. */
    EMPTY("empty");

    private final String wireValue;

    TenantInitialDataMode(String wireValue) {
        this.wireValue = wireValue;
    }

    public String wireValue() {
        return wireValue;
    }

    public static TenantInitialDataMode parse(String raw) {
        if (raw == null || raw.isBlank()) return null;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "sample", "mock", "demo" -> SAMPLE;
            case "import", "import_pos", "own_pos" -> IMPORT;
            case "empty", "none", "fresh", "start_empty" -> EMPTY;
            default -> throw new BusinessException(40001,
                    "initialDataMode must be sample, import or empty");
        };
    }

    /** Resolve new and legacy inputs. Explicit mode wins; legacy dummyData=true means sample. */
    public static TenantInitialDataMode resolve(String initialDataMode, Boolean legacyDummyData) {
        TenantInitialDataMode explicit = parse(initialDataMode);
        if (explicit != null) return explicit;
        return Boolean.TRUE.equals(legacyDummyData) ? SAMPLE : EMPTY;
    }
}
