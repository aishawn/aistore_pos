package com.orithos.modules.workspace;

import java.util.Locale;

/**
 * Which AI-only calls need an active AI trial. Read endpoints, history and
 * feedback stay available so expiring a trial never hides the user's data.
 */
public final class AiTrialAccessPolicy {
    private AiTrialAccessPolicy() {}

    public static boolean requiresActiveTrial(String method, String rawPath) {
        if (!"POST".equalsIgnoreCase(method)) return false;
        String path = normalize(rawPath);
        if (path == null) return false;
        if (path.equals("/api/ai/assistant") || path.startsWith("/api/ai/assistant/")) return true;
        if (path.equals("/api/ai/transcribe")) return true;
        if (path.equals("/api/ai/manager/daily-brief/refresh")) return true;
        if (path.startsWith("/api/ai/decisions/") && !path.endsWith("/feedback")) return true;
        return false;
    }

    /**
     * During preview, only the read-only assistant entry may be reached. Its
     * controller answers with the first-look wait instead of calling the AI;
     * deeper daily briefs and advice mutations remain fully gated.
     */
    public static boolean previewAllows(String method, String rawPath) {
        if (!"POST".equalsIgnoreCase(method)) return false;
        String path = normalize(rawPath);
        return "/api/ai/assistant".equals(path) || "/api/ai/transcribe".equals(path);
    }

    /** Sync/import traffic is allowed while starting a trial, but paused after expiry. */
    public static boolean isConnectorRefreshOrImport(String method, String rawPath) {
        if (!"POST".equalsIgnoreCase(method)) return false;
        String path = normalize(rawPath);
        if (path == null || !path.startsWith("/api/integrations/connectors/sources/")) return false;
        return path.endsWith("/sync") || path.endsWith("/test")
                || path.contains("/import/") || path.endsWith("/products/match-barcodes");
    }

    private static String normalize(String rawPath) {
        if (rawPath == null) return null;
        String path = rawPath.toLowerCase(Locale.ROOT).replaceAll("/{2,}", "/");
        if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        return path;
    }
}
