import { buildShopfrontOverview } from "./shopfront-overview.ts";
import { SERVICE_UPDATING_MESSAGE } from "./service-messages.ts";

const ACCESS_COOKIE = "orithos_access_token";
const TENANT_HOST = /^([a-z0-9-]+)\.orithos\.com\.au(?::\d+)?$/i;

type UserInfo = { isAdmin?: boolean; permissions?: string[] };

type AuthorizedRequest = {
  accessToken: string;
  tenantSlug: string;
};

type CrawlerResult = {
  status: number;
  payload: unknown;
};

function crawlerBaseUrl() {
  return (process.env.SHOPFRONT_CRAWLER_BASE_URL || "https://crawler.orithos.com.au")
    .replace(/\/+$/, "");
}

function backendBaseUrl() {
  return (process.env.BACKEND_URL || process.env.NEXT_PUBLIC_API_BASE_URL || "http://localhost:8080")
    .replace(/\/+$/, "");
}

function response(body: { code: number; message: string; data: unknown }, status: number) {
  return Response.json(body, {
    status,
    headers: { "Cache-Control": "no-store" },
  });
}

function failure(message: string, status: number) {
  return response({ code: status * 100, message, data: null }, status);
}

function cookie(request: Request, name: string) {
  const pair = request.headers.get("cookie")?.split(";").map((part) => part.trim())
    .find((part) => part.startsWith(`${name}=`));
  return pair ? decodeURIComponent(pair.slice(name.length + 1)) : undefined;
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

function upstreamJson(value: unknown): Record<string, unknown> {
  return value && typeof value === "object" && !Array.isArray(value)
    ? value as Record<string, unknown>
    : {};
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
    const userResponse = await fetch(`${backendBaseUrl()}/api/auth/me`, {
      headers,
      cache: "no-store",
      signal: AbortSignal.timeout(8_000),
    });
    const payload = await userResponse.json().catch(() => null) as { code?: number; data?: UserInfo } | null;
    if (!userResponse.ok) {
      // A redeploy restarts the backend: say it is updating instead of
      // telling the user their session could not be verified.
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

async function crawlerRequest(
  path: string,
  method: "GET" | "POST" | "PUT",
  body?: unknown,
): Promise<CrawlerResult> {
  const token = process.env.SHOPFRONT_INTEGRATION_TOKEN?.trim();
  if (!token) return { status: 503, payload: null };

  try {
    const headers: Record<string, string> = {
      Accept: "application/json",
      Authorization: `Bearer ${token}`,
    };
    if (body !== undefined) headers["Content-Type"] = "application/json";
    const upstream = await fetch(`${crawlerBaseUrl()}${path}`, {
      method,
      headers,
      body: body === undefined ? undefined : JSON.stringify(body),
      cache: "no-store",
      signal: AbortSignal.timeout(15_000),
    });
    const payload = await upstream.json().catch(() => null);
    return { status: upstream.status, payload };
  } catch {
    return { status: 502, payload: null };
  }
}

function sourceFromSchedule(payload: unknown, tenantSlug: string): string | null {
  const targets = upstreamJson(upstreamJson(payload).pos_targets);
  for (const [source, entries] of Object.entries(targets)) {
    if (!Array.isArray(entries)) continue;
    if (entries.some((entry) => String(entry).toLowerCase() === tenantSlug)) return source;
  }
  return null;
}

function storeFromList(payload: unknown, sourceKey: string): Record<string, unknown> | null {
  const list = Array.isArray(payload)
    ? payload
    : Array.isArray(upstreamJson(payload).data)
      ? upstreamJson(payload).data as unknown[]
      : [];
  for (const entry of list) {
    const store = upstreamJson(entry);
    if (String(store.store_key ?? "") === sourceKey) return store;
  }
  return null;
}

function authMode(store: Record<string, unknown>): "web_session" | "oauth" | "unknown" {
  const mode = String(store.auth_mode ?? "").toLowerCase();
  return mode === "web_session" || mode === "oauth" ? mode : "unknown";
}

function upstreamFailureStatus(status: number): number {
  if (status === 409) return 409;
  if (status === 503) return 503;
  if (status === 400 || status === 404) return 404;
  if (status === 401 || status === 403) return 403;
  if (status === 429) return 429;
  return 502;
}

function signInFailure(mode: "web_session" | "oauth" | "unknown", status: number): Response {
  if (status === 503) {
    return failure("Shopfront sign-in storage isn't configured. Ask an administrator.", 503);
  }
  if (status === 429) {
    return failure("Shopfront is rate-limiting requests. Try again shortly.", 429);
  }
  if (status === 409) {
    return failure("This store uses a different Shopfront sign-in method.", 409);
  }
  if (status === 404 || status === 400) {
    return failure("This store isn't linked to a Shopfront outlet yet.", 404);
  }
  if (status === 401 || status === 403) {
    return failure(
      mode === "oauth"
        ? "Shopfront authorisation needs renewal."
        : "Shopfront didn't accept the saved sign-in. Update the credentials and try again.",
      401,
    );
  }
  return failure("Shopfront couldn't be reached. Try again in a moment.", upstreamFailureStatus(status));
}

async function scheduleAndSource(auth: AuthorizedRequest): Promise<
  { schedule: unknown; sourceKey: string | null } | Response
> {
  const schedule = await crawlerRequest("/api/sync/schedule", "GET");
  if (schedule.status < 200 || schedule.status >= 300 || !schedule.payload) {
    if (schedule.status === 502 || schedule.status === 503 || schedule.status === 504) {
      return failure(SERVICE_UPDATING_MESSAGE, 503);
    }
    return failure("Shopfront source mapping is unavailable. Try again in a moment.", 502);
  }
  return {
    schedule: schedule.payload,
    sourceKey: sourceFromSchedule(schedule.payload, auth.tenantSlug),
  };
}

export async function readShopfrontOverview(request: Request): Promise<Response> {
  const auth = await authorize(request);
  if (auth instanceof Response) return auth;

  const mapped = await scheduleAndSource(auth);
  if (mapped instanceof Response) return mapped;
  const { schedule, sourceKey } = mapped;
  if (!sourceKey) {
    return response({
      code: 0,
      message: "OK",
      data: buildShopfrontOverview({
        generatedAt: new Date().toISOString(),
        sourceKey: null,
        targetKey: auth.tenantSlug,
        schedule,
        stores: null,
        status: null,
      }),
    }, 200);
  }

  const [status, stores] = await Promise.all([
    crawlerRequest(`/api/sync/status?store=${encodeURIComponent(sourceKey)}`, "GET"),
    crawlerRequest("/api/stores", "GET"),
  ]);
  const statusOk = status.status >= 200 && status.status < 300 && status.payload !== null;
  const storesOk = stores.status >= 200 && stores.status < 300 && stores.payload !== null;

  return response({
    code: 0,
    message: "OK",
    data: buildShopfrontOverview({
      generatedAt: new Date().toISOString(),
      sourceKey,
      targetKey: auth.tenantSlug,
      schedule,
      stores: storesOk ? stores.payload : null,
      status: statusOk ? status.payload : null,
    }),
  }, 200);
}

export async function testShopfrontConnection(request: Request): Promise<Response> {
  const auth = await authorize(request);
  if (auth instanceof Response) return auth;

  const mapped = await scheduleAndSource(auth);
  if (mapped instanceof Response) return mapped;
  if (!mapped.sourceKey) {
    return failure("No Shopfront source is configured for this store", 404);
  }

  const stores = await crawlerRequest("/api/stores", "GET");
  if (stores.status < 200 || stores.status >= 300) {
    return failure("Shopfront connection status is unavailable. Try again in a moment.", 502);
  }
  const store = stores.status >= 200 && stores.status < 300
    ? storeFromList(stores.payload, mapped.sourceKey)
    : null;
  if (!store) return failure("The Shopfront source isn't active.", 404);
  const mode = authMode(store);

  const testedAt = new Date().toISOString();
  if (mode === "web_session") {
    const result = await crawlerRequest(
      `/api/stores/${encodeURIComponent(mapped.sourceKey)}/web-session/probe`,
      "POST",
    );
    if (result.status < 200 || result.status >= 300) {
      return signInFailure(mode, result.status);
    }
    const outletCount = Number(upstreamJson(result.payload).outlet_count);
    return response({
      code: 0,
      message: "Connection verified",
      data: {
        ok: true,
        authMode: mode,
        outletCount: Number.isFinite(outletCount) ? outletCount : null,
        testedAt,
      },
    }, 200);
  }
  if (mode === "oauth") {
    const result = await crawlerRequest(
      `/api/stores/${encodeURIComponent(mapped.sourceKey)}/shopfront-settings`,
      "GET",
    );
    if (result.status < 200 || result.status >= 300) {
      return signInFailure(mode, result.status);
    }
    return response({
      code: 0,
      message: "Connection verified",
      data: { ok: true, authMode: mode, outletCount: null, testedAt },
    }, 200);
  }
  return failure("This Shopfront source uses an unsupported sign-in method.", 409);
}

function parseStringField(value: unknown): string | null {
  return typeof value === "string" ? value : null;
}

export async function saveShopfrontCredentials(request: Request): Promise<Response> {
  const auth = await authorize(request);
  if (auth instanceof Response) return auth;

  const mapped = await scheduleAndSource(auth);
  if (mapped instanceof Response) return mapped;
  if (!mapped.sourceKey) {
    return failure("No Shopfront source is configured for this store", 404);
  }

  let payload: Record<string, unknown>;
  try {
    const parsed = await request.json();
    payload = upstreamJson(parsed);
  } catch {
    return failure("Enter a Shopfront username and password.", 400);
  }
  const username = (parseStringField(payload.username) ?? "").trim();
  const password = parseStringField(payload.password) ?? "";
  if (!username || !password) {
    return failure("Enter a Shopfront username and password.", 400);
  }
  if (username.length > 200 || password.length > 1024) {
    return failure("The Shopfront username or password is too long.", 400);
  }

  const stores = await crawlerRequest("/api/stores", "GET");
  if (stores.status < 200 || stores.status >= 300) {
    return failure("Shopfront connection status is unavailable. Try again in a moment.", 502);
  }
  const store = stores.status >= 200 && stores.status < 300
    ? storeFromList(stores.payload, mapped.sourceKey)
    : null;
  if (!store) return failure("The Shopfront source isn't active.", 404);
  if (authMode(store) !== "web_session") {
    return failure("This store uses Shopfront authorisation, not a username and password.", 409);
  }

  const result = await crawlerRequest(
    `/api/stores/${encodeURIComponent(mapped.sourceKey)}/web-session`,
    "PUT",
    { username, password },
  );
  if (result.status < 200 || result.status >= 300) {
    return signInFailure("web_session", result.status);
  }
  return response({
    code: 0,
    message: "Shopfront sign-in details saved",
    data: { saved: true, authMode: "web_session" },
  }, 200);
}

export async function triggerShopfrontSync(request: Request): Promise<Response> {
  const auth = await authorize(request);
  if (auth instanceof Response) return auth;

  const mapped = await scheduleAndSource(auth);
  if (mapped instanceof Response) return mapped;
  if (!mapped.sourceKey) {
    return failure("No Shopfront source is configured for this store", 404);
  }

  let scope: unknown;
  try {
    scope = upstreamJson(await request.json()).scope;
  } catch {
    return failure("Choose what to sync.", 400);
  }
  if (scope !== "store" && scope !== "settings") {
    return failure("Choose what to sync.", 400);
  }

  const path = scope === "settings"
    ? `/api/stores/${encodeURIComponent(mapped.sourceKey)}/settings/import`
    : `/api/stores/${encodeURIComponent(mapped.sourceKey)}/sync`;
  const result = await crawlerRequest(path, "POST");
  if (result.status === 409) {
    return failure("A Shopfront sync is already running. Wait for it to finish.", 409);
  }
  if (result.status < 200 || result.status >= 300) {
    return failure(
      scope === "settings"
        ? "The settings sync couldn't be started. Try again in a moment."
        : "The store sync couldn't be started. Try again in a moment.",
      upstreamFailureStatus(result.status),
    );
  }
  const upstream = upstreamJson(result.payload);
  return response({
    code: 0,
    message: scope === "settings" ? "Settings sync queued" : "Store sync queued",
    data: {
      scope,
      status: typeof upstream.status === "string" ? upstream.status : "queued",
      jobId: typeof upstream.job_id === "number" ? upstream.job_id : null,
    },
  }, 200);
}
