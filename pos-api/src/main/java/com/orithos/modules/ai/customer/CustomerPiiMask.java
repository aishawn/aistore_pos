package com.orithos.modules.ai.customer;

import java.util.Locale;

/**
 * Masks customer contact details before they leave a POS AI answer. The model
 * and the browser receive a redacted value; it is never a reversible format.
 */
public final class CustomerPiiMask {

    private CustomerPiiMask() {
    }

    public static String phone(String value) {
        if (value == null) return null;
        String raw = value.trim();
        if (raw.isEmpty()) return raw;
        String digits = raw.replaceAll("\\D", "");
        if (digits.length() <= 4) return "*".repeat(raw.length());
        if (digits.length() <= 7) {
            return digits.substring(0, 2) + "*".repeat(digits.length() - 4) + digits.substring(digits.length() - 2);
        }
        return digits.substring(0, 3) + "****" + digits.substring(digits.length() - 3);
    }

    public static String email(String value) {
        if (value == null) return null;
        String raw = value.trim();
        if (raw.isEmpty()) return raw;
        int at = raw.indexOf('@');
        if (at <= 0) return "****";
        String local = raw.substring(0, at);
        String domain = raw.substring(at);
        String maskedLocal;
        if (local.length() == 1) {
            maskedLocal = "*";
        } else if (local.length() == 2) {
            maskedLocal = local.charAt(0) + "*";
        } else {
            maskedLocal = local.charAt(0) + "***" + local.charAt(local.length() - 1);
        }
        return maskedLocal + domain;
    }

    public static String revisionValue(String fieldName, String value) {
        if (value == null) return null;
        String field = fieldName == null ? "" : fieldName.toLowerCase(Locale.ROOT);
        if (field.contains("email") || field.contains("e-mail")) return email(value);
        if (field.contains("phone") || field.contains("mobile") || field.contains("telephone")
                || field.contains("contact")) return phone(value);
        return value;
    }
}
