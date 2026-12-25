package com.orithos.modules.ai;

/**
 * Request-scoped answer-language preference.
 *
 * <p>The Telegram Mini App and the main POS assistant both send an explicit
 * preference.  That preference has to apply to deterministic reports,
 * clarifications and workflow briefs as well as to model-written answers;
 * otherwise “always answer in Chinese” only works for part of the assistant.
 * The preference is kept on the request thread and cleared in a finally block
 * by {@link PosAssistantGraphService}.</p>
 */
public final class AssistantResponseLanguage {

    private static final ThreadLocal<String> REQUEST_PREFERENCE = new ThreadLocal<>();

    private AssistantResponseLanguage() {}

    public static String normalize(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (value) {
            case "zh", "en" -> value;
            default -> "auto";
        };
    }

    /** Bind the validated request preference for all renderers on this thread. */
    public static void bind(String raw) {
        REQUEST_PREFERENCE.set(normalize(raw));
    }

    public static void clear() {
        REQUEST_PREFERENCE.remove();
    }

    public static String current() {
        return normalize(REQUEST_PREFERENCE.get());
    }

    /**
     * Whether a deterministic renderer should use its Chinese variant.
     * No binding means legacy behaviour (follow the question's language).
     */
    public static boolean isChinese(String question) {
        return isChinese(REQUEST_PREFERENCE.get(), question);
    }

    /**
     * Resolve the answer language from an explicit preference and the question.
     * A Chinese question always gets a Chinese answer, regardless of a saved
     * English preference. Otherwise an explicit "zh" preference still forces
     * Chinese, and "auto"/"en" answer in English.
     */
    public static boolean isChinese(String preference, String question) {
        if (containsChinese(question)) return true;
        return "zh".equals(normalize(preference));
    }

    /** Whether the question itself is written with Han characters. */
    public static boolean containsChinese(String question) {
        return question != null && question.matches("(?s).*[\\u3400-\\u9fff].*");
    }
}
