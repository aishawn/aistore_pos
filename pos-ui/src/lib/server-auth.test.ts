import assert from "node:assert/strict";
import { test } from "node:test";
import { NextResponse } from "next/server";
import { ACCESS_COOKIE, REFRESH_COOKIE, clearAuthCookies } from "./server-auth.ts";

test("clearAuthCookies expires the current and legacy path-scoped session cookies", () => {
  const response = NextResponse.json({ code: 0, message: "ok", data: null });

  clearAuthCookies(response);

  const cleared = response.headers.getSetCookie().map((header) => {
    const name = header.split("=", 1)[0];
    const path = /(?:^|;\s*)Path=([^;]+)/i.exec(header)?.[1];
    return `${name} ${path}`;
  });

  assert.ok(cleared.includes(`${ACCESS_COOKIE} /`), "current access cookie");
  assert.ok(cleared.includes(`${ACCESS_COOKIE} /api`), "legacy access cookie");
  assert.ok(cleared.includes(`${REFRESH_COOKIE} /`), "current refresh cookie");
  assert.ok(cleared.includes(`${REFRESH_COOKIE} /api/auth`), "legacy refresh cookie");
});
