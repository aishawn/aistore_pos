import { NextRequest } from "next/server";
import {
  ACCESS_COOKIE,
  authProxyError,
  bearerAuthorization,
  isSameOrigin,
  passThroughAuthJson,
  postAuthBackend,
  respondWithAuthTokens,
} from "@/lib/server-auth";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST(request: NextRequest) {
  // Bearer API clients (mobile/mini app) have no cookies; forward their token
  // and return the JSON token pair instead of moving it into cookies.
  const bearer = bearerAuthorization(request);
  if (!bearer && !isSameOrigin(request)) return authProxyError("Cross-origin work context changes are not allowed", 403);
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  const authorization = bearer ?? (accessToken ? `Bearer ${accessToken}` : null);
  if (!authorization) return authProxyError("Your session has expired. Please sign in again.", 401);
  let body: unknown;
  try { body = await request.json(); } catch { return authProxyError("Invalid work context request", 400); }
  try {
    // Bearer calls have no host-derived tenant on the internal hop, so forward
    // the public host headers; the Java API-token filter requires a store tenant.
    const backendResponse = await postAuthBackend("work-context", body, authorization, bearer ? request : null);
    return bearer ? await passThroughAuthJson(backendResponse) : await respondWithAuthTokens(backendResponse);
  } catch {
    return authProxyError("Authentication service is unavailable", 502);
  }
}
