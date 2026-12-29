import { SERVICE_UPDATING_MESSAGE } from "./service-messages.ts";

const ACCESS_COOKIE = "orithos_access_token";
const TENANT_HOST = /^([a-z0-9-]+)\.orithos\.com\.au(?::\d+)?$/i;

function crawlerBaseUrl() {
  return (process.env.SHOPFRONT_CRAWLER_BASE_URL || "https://crawler.orithos.com.au").replace(/\/+$/, "");
}

type UserInfo = { isAdmin?: boolean; permissions?: string[] };

type AuthorizedRequest = {
  accessToken: string;
  tenantSlug: string;
};

function response(
  body: { code: number; message: string; data: unknown },
  status: number,
) {
  return Response.json(body, { status, headers: { "Cache-Control": "no-store" } });
}

function failure(message: string, status: number) {
  return response({ code: status * 100, message, data: null }, status);
}

function cookie(request: Request, name: string) {
  const pair = request.headers.get("cookie")?.split(";").map((part) => part.trim())
    .find((part) => part.startsWith(`${name}=`));
  return pair ? decodeURIComponent(pair.slice(name.length + 1)) : undefined;
}

function requestBackendUrl() {
  return (process.env.BACKEND_URL || process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080").replace(/\/+$/, "");
}

function isSameOrigin(request: Request) {
  const originHeader = request.headers.get("origin");
  if (!originHeader) return true;
  try {
    const origin = new URL(originHeader).origin;
    const requestUrl = new URL(request.url);
    const forwardedHost = request.headers.get("x-forwarded-host")?.split(",")[0].trim();
    const host = forwardedHost || request.headers.get("host") || requestUrl.host;
    const forwardedProto = request.headers.get("x-forwarded-proto")?.split(",")[0].trim();
    const protocol = forwardedProto || requestUrl.protocol.slice(0, -1);
    return origin === `${protocol}://${host}` || origin === requestUrl.origin;
  } catch {
    return false;
  }
}

async function authorize(request: Request): Promise<AuthorizedRequest | Response> {
  if (!isSameOrigin(request)) return failure("Cross-origin request is not allowed", 403);

  const accessToken = cookie(request, ACCESS_COOKIE);
  if (!accessToken) return failure("Your session has expired. Please sign in again.", 401);

  const forwardedHost = request.headers.get("x-forwarded-host")?.split(",")[0].trim()
    || request.headers.get("host");
  const tenantSlug = forwardedHost?.match(TENANT_HOST)?.[1]?.toLowerCase();
  const headers: Record<string, string> = { Authorization: `Bearer ${accessToken}` };
  if (forwardedHost) headers["X-Forwarded-Host"] = forwardedHost;
  if (tenantSlug) headers["X-Orithos-Tenant-Slug"] = tenantSlug;

  try {
    const userResponse = await fetch(`${requestBackendUrl()}/api/auth/me`, {
      headers,
      cache: "no-store",
      signal: AbortSignal.timeout(8_000),
    });
    const payload = await userResponse.json().catch(() => null) as { code?: number; data?: UserInfo } | null;
    if (!userResponse.ok) {
      if (userResponse.status === 502 || userResponse.status === 503 || userResponse.status === 504) {
        return failure(SERVICE_UPDATING_MESSAGE, 503);
      }
      return failure("Unable to verify the current Orithos session", 401);
    }
    if (payload?.code !== 0 || !payload.data) {
      if (typeof payload?.code === "number" && payload.code >= 50000 && payload.code < 60000) {
        return failure(SERVICE_UPDATING_MESSAGE, 503);
      }
      return failure("Unable to verify the current Orithos session", 401);
    }
    const user = payload.data;
    if (!user.isAdmin && !user.permissions?.includes("settings.integrations")) {
      return failure("Settings integrations permission is required", 403);
    }
    if (!tenantSlug) return failure("A store host is required", 400);
    return { accessToken, tenantSlug };
  } catch {
    return failure(SERVICE_UPDATING_MESSAGE, 503);
  }
}

async function crawlerRequest(path: string, method: "GET" | "POST") {
  const token = process.env.SHOPFRONT_INTEGRATION_TOKEN?.trim();
  if (!token) return { status: 503, payload: null };

  try {
    const upstream = await fetch(`${crawlerBaseUrl()}${path}`, {
      method,
      headers: { Accept: "application/json", Authorization: `Bearer ${token}` },
      cache: "no-store",
      signal: AbortSignal.timeout(15_000),
    });
    const payload = await upstream.json().catch(() => null) as Record<string, unknown> | null;
    return { status: upstream.status, payload };
  } catch {
    return { status: 502, payload: null };
  }
}

/**
 * Resolve the Shopfront source that feeds this store from the crawler's
 * server-side target map. Never accept a caller-supplied store key: a store
 * administrator may only operate on the source that owns their tenant.
 */
async function resolveSourceStore(tenantSlug: string): Promise<string | Response> {
  const schedule = await crawlerRequest("/api/sync/schedule", "GET");
  if (schedule.status < 200 || schedule.status >= 300 || !schedule.payload) {
    return failure("Shopfront source mapping is unavailable", 502);
  }
  const targets = schedule.payload.pos_targets;
  if (!targets || typeof targets !== "object" || Array.isArray(targets)) {
    return failure("Shopfront source mapping is unavailable", 502);
  }
  for (const [source, list] of Object.entries(targets as Record<string, unknown>)) {
    if (Array.isArray(list) && list.some((target) => String(target).toLowerCase() === tenantSlug)) {
      return source;
    }
  }
  return failure("No Shopfront source is configured for this store", 404);
}

export async function triggerSettingsImport(request: Request) {
  const auth = await authorize(request);
  if (auth instanceof Response) return auth;

  const storeKey = await resolveSourceStore(auth.tenantSlug);
  if (storeKey instanceof Response) return storeKey;

  const result = await crawlerRequest(`/api/stores/${encodeURIComponent(storeKey)}/settings/import`, "POST");
  if (result.status < 200 || result.status >= 300 || !result.payload) {
    const status = result.status === 409 ? 409 : result.status === 503 ? 503 : 502;
    const message = status === 409
      ? "A crawler sync is already active for this store"
      : status === 503
        ? "Store import integration is not configured"
        : "Settings import could not be started";
    return failure(message, status);
  }

  return response({ code: 0, message: "Settings import queued", data: result.payload }, 200);
}

export async function readSettingsImportStatus(request: Request) {
  const auth = await authorize(request);
  if (auth instanceof Response) return auth;

  const storeKey = await resolveSourceStore(auth.tenantSlug);
  if (storeKey instanceof Response) return storeKey;

  const result = await crawlerRequest(`/api/sync/status?store=${encodeURIComponent(storeKey)}`, "GET");
  if (result.status < 200 || result.status >= 300 || !result.payload) {
    return failure("Settings import status is unavailable", 502);
  }

  const job = latestSettingsJob(result.payload, storeKey);
  const data = job ? {
    job_id: job.id,
    status: job.status,
    phase: job.phase,
    started_at: job.started_at,
    finished_at: job.finished_at,
  } : null;
  return response({ code: 0, message: "OK", data }, 200);
}

function latestSettingsJob(payload: Record<string, unknown>, storeKey: string): Record<string, unknown> | undefined {
  // The recent-job list is capped at 20 rows, so prefer the per-type health
  // summary which retains the latest settings import even after an hourly
  // sync has pushed older jobs out of that list.
  const health = payload.sync_health;
  const storeHealth = health && typeof health === "object" && !Array.isArray(health)
    ? (health as Record<string, unknown>)[storeKey]
    : undefined;
  const byType = storeHealth && typeof storeHealth === "object" && !Array.isArray(storeHealth)
    ? (storeHealth as Record<string, unknown>).by_type
    : undefined;
  const settingsHealth = byType && typeof byType === "object" && !Array.isArray(byType)
    ? (byType as Record<string, unknown>).settings_import
    : undefined;
  const latest = settingsHealth && typeof settingsHealth === "object" && !Array.isArray(settingsHealth)
    ? (settingsHealth as Record<string, unknown>).latest_terminal
    : undefined;
  if (latest && typeof latest === "object" && !Array.isArray(latest)) {
    return latest as Record<string, unknown>;
  }
  const rows = Array.isArray(payload.data) ? payload.data : [];
  return rows.find((row) => row && typeof row === "object"
    && (row as Record<string, unknown>).type === "settings_import") as Record<string, unknown> | undefined;
}
