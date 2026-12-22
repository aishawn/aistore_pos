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
  // Bearer API clients have no cookies; forward their token and keep the JSON
  // token pair in the response body rather than setting cookies.
  const bearer = bearerAuthorization(request);
  if (!bearer && !isSameOrigin(request)) return authProxyError("Cross-origin password changes are not allowed", 403);
  const accessToken = request.cookies.get(ACCESS_COOKIE)?.value;
  const authorization = bearer ?? (accessToken ? `Bearer ${accessToken}` : null);
  if (!authorization) return authProxyError("Your session has expired. Please sign in again.", 401);
  let body: unknown;
  try { body = await request.json(); } catch { return authProxyError("Invalid password change request", 400); }
  try {
    // Preserve the signed-in session when the old password is wrong. The
    // backend issues and stores a replacement refresh token only on success.
    const backendResponse = await postAuthBackend("change-password", body, authorization);
    return bearer ? await passThroughAuthJson(backendResponse) : await respondWithAuthTokens(backendResponse);
  } catch {
    return authProxyError("Authentication service is unavailable", 502);
  }
}
