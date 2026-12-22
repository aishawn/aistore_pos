import { NextRequest, NextResponse } from "next/server";
import {
  ACCESS_COOKIE,
  authProxyError,
  bearerAuthorization,
  clearAuthCookies,
  isSameOrigin,
  passThroughAuthJson,
  postAuthBackend,
  REFRESH_COOKIE,
  respondWithAuthTokens,
} from "@/lib/server-auth";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

async function isUnauthorized(response: Response) {
  if (response.status === 401) return true;
  const payload = await response.clone().json().catch(() => null) as { code?: number } | null;
  return payload?.code === 40100 || payload?.code === 40103;
}

export async function POST(request: NextRequest) {
  // Bearer API clients (mobile/mini app) have no cookie session to clear.
  // Forward their token so the backend revokes that session and return its
  // JSON envelope; the browser cookie flow below stays unchanged.
  const bearer = bearerAuthorization(request);
  if (bearer) {
    try {
      // Forward the public host so the backend resolves the store tenant for
      // the API-token filter (a Bearer-only client sends no tenant elsewhere).
      return await passThroughAuthJson(await postAuthBackend("logout", undefined, bearer, request));
    } catch {
      return authProxyError("Authentication service is unavailable", 502);
    }
  }

  if (!isSameOrigin(request)) {
    const rejected = NextResponse.json({ code: 40300, message: "Cross-origin logout is not allowed", data: null }, { status: 403 });
    clearAuthCookies(rejected);
    return rejected;
  }

  const refreshToken = request.cookies.get(REFRESH_COOKIE)?.value;
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  let authorization = accessToken ? `Bearer ${accessToken}` : null;
  try {
    let logoutResponse = authorization
      ? await postAuthBackend("logout", undefined, authorization)
      : null;

    if ((!logoutResponse || await isUnauthorized(logoutResponse)) && refreshToken) {
      const refreshResponse = await postAuthBackend("refresh", { refreshToken });
      const refreshPayload = await refreshResponse.clone().json().catch(() => null) as { code?: number; data?: { accessToken?: string } } | null;
      const refreshed = await respondWithAuthTokens(refreshResponse, true);
      if (refreshed.ok && refreshPayload?.code === 0 && refreshPayload.data?.accessToken) {
        authorization = `Bearer ${refreshPayload.data.accessToken}`;
        logoutResponse = await postAuthBackend("logout", undefined, authorization);
      }
    }

    // Clear the browser session even if the backend is unreachable. The user
    // can always sign in again; the backend refresh token is also revoked
    // whenever its service is reachable.
    const response = logoutResponse && logoutResponse.ok
      ? await respondWithAuthTokens(logoutResponse, true)
      : NextResponse.json({ code: 0, message: "ok", data: null }, { status: 200 });
    response.cookies.delete("orithos_odoo_session");
    clearAuthCookies(response);
    return response;
  } catch {
    const response = NextResponse.json({ code: 0, message: "ok", data: null }, { status: 200 });
    response.cookies.delete("orithos_odoo_session");
    clearAuthCookies(response);
    return response;
  }
}
