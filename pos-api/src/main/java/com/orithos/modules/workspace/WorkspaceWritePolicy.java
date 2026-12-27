package com.orithos.modules.workspace;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * Central deny-by-default policy for state-changing HTTP requests in AI-only
 * stores. It is a safety net in front of the existing controllers, not a
 * replacement for the domain checks inside the POS services.
 *
 * <p>GET/HEAD/OPTIONS keep working so the existing read-only AI/report pages
 * can be reused. Every non-safe method is denied unless it belongs to a
 * deliberately non-ledger capability below. New AI-only write surfaces must be
 * added here with a test; POS mutations must never be added.</p>
 */
public final class WorkspaceWritePolicy {

    private WorkspaceWritePolicy() {}

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS");

    /**
     * Writes that are not part of the retail ledger and are legitimate in an
     * AI-only workspace. Paths are matched on whole segments.
     *
     * <p>Deliberately excluded: /api/sell, /api/sales, /api/products,
     * /api/stocktakes, /api/orders, /api/replenishment/approvals,
     * /api/register-closures, AI command confirmation and the native
     * purchasing endpoints behind /api/ai/replenishment and /api/ai/retail.</p>
     */
    private static final String[] AI_ONLY_WRITES = {
            "/api/auth",                         // login, refresh, logout, invitations, password
            "/api/users",                        // staff accounts
            "/api/roles",
            "/api/permissions",
            "/api/outlets",                      // store setup, never the ledger itself
            "/api/integrations/connectors",      // read-only POS ingestion + mapping
            "/api/integrations/shopfront-ai",    // reused Shopfront crawler sign-in + read-only sync
            "/api/pos-activation",                // explicit, preview-first cutover to the native ledger
            "/api/workspace/ai-only-preview",    // reversible preview over the native ledger; never a ledger write
            "/api/ai/forecast/stockout-loss",   // read-only forecast estimate computed via POST; writes nothing
            "/api/ai/assistant",                 // read-only assistant turn (writes chat history)
            "/api/ai/transcribe",                // speech-to-text for the assistant composer; writes no store data
            "/api/ai/decisions",                 // accept / dismiss feedback only
            "/api/ai/manager/daily-brief",       // manager brief + feedback
            "/api/ai/retail/marks",              // snooze / hide suggestion marks
            "/api/notifications"
    };

    public static boolean allows(WorkspaceMode mode, String method, String rawPath) {
        if (mode != WorkspaceMode.AI_ONLY) return true;
        if (method == null) return false;
        if (SAFE_METHODS.contains(method.trim().toUpperCase(Locale.ROOT))) return true;
        String path = normalize(rawPath);
        if (path == null) return false;
        for (String root : AI_ONLY_WRITES) {
            if (path.equals(root) || path.startsWith(root + "/")) return true;
        }
        return false;
    }

    /**
     * In POS_ENABLED, ledger-changing HTTP writes also need an ACTIVE native
     * authority. Non-ledger account/admin/cutover paths stay available so an
     * operator can recover an inconsistent store.
     */
    private static final String[] NON_LEDGER_WRITES = {
            "/api/auth", "/api/users", "/api/roles", "/api/permissions",
            "/api/outlets", "/api/notifications", "/api/pos-activation"
    };

    public static boolean requiresNativeAuthority(String method, String rawPath) {
        if (method == null || SAFE_METHODS.contains(method.trim().toUpperCase(Locale.ROOT))) return false;
        String path = normalize(rawPath);
        if (path == null) return true;
        for (String root : NON_LEDGER_WRITES) {
            if (path.equals(root) || path.startsWith(root + "/")) return false;
        }
        return true;
    }

    /** Normalise the request path before matching so obvious spelling tricks cannot bypass it. */
    static String normalize(String rawPath) {
        if (rawPath == null) return null;
        String path;
        try {
            path = URLDecoder.decode(rawPath, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException e) {
            return null;
        }
        int query = path.indexOf('?');
        if (query >= 0) path = path.substring(0, query);
        int hash = path.indexOf('#');
        if (hash >= 0) path = path.substring(0, hash);
        path = path.replace('\\', '/');
        path = path.replaceAll("/{2,}", "/").toLowerCase(Locale.ROOT);
        if (path.length() > 1 && path.endsWith("/")) path = path.substring(0, path.length() - 1);
        // Reject ambiguous paths instead of trying to resolve them: the deny
        // list must never be reachable through an allowlisted prefix.
        if (path.contains(";") || path.contains("/../") || path.contains("/./")
                || path.endsWith("/..") || path.endsWith("/.")) return null;
        return path;
    }
}
