import test from "node:test";
import assert from "node:assert/strict";

import {
  COMMAND_MAX_ITEMS,
  commandCanCancel,
  commandConfirmationText,
  commandErrorText,
  commandExcludedReason,
  commandIsReplenishment,
  commandRequiresConfirmation,
  compactCommandResponse,
  effectiveCommandStatus,
  formatCommandValue,
  isCommandConfirmation,
  isCommandId,
  looksLikeAssistantWriteCommand,
  operationsPreviewIntent,
} from "../extension/lib/answer-command.js";
import {
  OrithosApiError,
  cancelCommand,
  confirmCommand,
  parseCommand,
} from "../extension/lib/api.js";

const COMMAND_ID = "11111111-2222-4333-8444-555555555555";
const SESSION = { store: "skr", accessToken: "token-1" };

function jsonResponse(body, { status = 200 } = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "content-type": "application/json" },
  });
}

function command(overrides = {}) {
  return {
    commandId: COMMAND_ID,
    type: "EDIT_PRODUCT_PRICE",
    status: "PREVIEWED",
    confidence: 0.92,
    requiresConfirmation: true,
    summary: "Set Peroni price to 12.50",
    version: "2026-12-30T00:00:00Z|3",
    expiresAt: new Date(Date.now() + 10 * 60_000).toISOString(),
    items: [
      { id: 9, name: "Peroni", field: "price", before: "11.00", after: "12.50", reason: "Match supplier" },
    ],
    excludedItems: [{ name: "Amstel", reason: "No matched SKU" }],
    changes: { price: { before: "11.00", after: "12.50" } },
    writeRequests: ["EDIT_PRODUCT_PRICE"],
    secretPayload: "drop-me",
    ...overrides,
  };
}

test("extension write-command routing matches the web POS routing cases", () => {
  for (const question of [
    "Show replenishment suggestions with results",
    "Show replenishment suggestions with no results",
    "Retry replenishment suggestions after a service error",
    "What should I restock?",
    "哪些商品需要补货",
    "展示补货建议",
    "列出最近购买的客户手机号和邮箱",
    "哪些商品最近更新过？",
    "查询最近修改过的价格",
    "How many customers updated their email?",
    "列出待更新的价格",
    "哪些价格需要更新？",
    "Did the supplier update the price?",
    "把最近购买的客户手机号列出来",
    "把昨天销售额按天列出来",
  ]) assert.equal(looksLikeAssistantWriteCommand(question), false, question);

  for (const question of [
    "Restock beer to 30",
    "把红酒补货到 12",
    "Update product price to 20",
    "Change customer phone to 0412000000",
    "Rename the product Peroni to Peroni Zero",
    "Increase beer price by 10%",
    "Set the price of Amstel to 24.99",
    "修改客户张三的邮箱为zhang@example.com",
    "更新商品Peroni的售价为12.50",
    "把商品Peroni改名为Peroni Zero",
    "把这款商品的价格改成 25",
  ]) assert.equal(looksLikeAssistantWriteCommand(question), true, question);
});

test("operations previews never enter the command parser", () => {
  for (const [question, expected] of [
    ["What should I restock?", "replenishment"],
    ["哪些商品需要补货", "replenishment"],
    ["Show me this week's sales performance", "sales_week"],
    ["本周销售额", "sales_week"],
    ["How can I grow my store?", "opportunities"],
    ["如何把店做好", "opportunities"],
  ]) {
    assert.equal(operationsPreviewIntent(question), expected, question);
    assert.equal(looksLikeAssistantWriteCommand(question), false, question);
  }
  assert.equal(operationsPreviewIntent("Update product price to 20"), null);
});

test("command confirmation is an exact confirmation word only", () => {
  for (const value of ["确认", "确认修改", "确认执行", "confirm", "Confirmed", "execute", "  confirm  "]) {
    assert.equal(isCommandConfirmation(value), true, value);
  }
  for (const value of ["确认一下", "please confirm", "confirm now", "yes", "", "确认取消"]) {
    assert.equal(isCommandConfirmation(value), false, value);
  }
  assert.equal(commandConfirmationText(command(), "zh"), "确认修改");
  assert.equal(commandConfirmationText(command(), "en"), "confirm");
});

test("compactCommandResponse keeps only the reviewed command contract", () => {
  const compact = compactCommandResponse(command());
  assert.ok(compact);
  assert.equal(compact.commandId, COMMAND_ID);
  assert.equal(compact.type, "EDIT_PRODUCT_PRICE");
  assert.equal(compact.status, "PREVIEWED");
  assert.equal(compact.version, "2026-12-30T00:00:00Z|3");
  assert.equal(JSON.stringify(compact).includes("secret"), false);
  assert.deepEqual(Object.keys(compact.items[0]).sort(), ["after", "before", "field", "id", "name", "reason", "status"]);
  assert.equal(compact.items[0].after, "12.50");
  assert.equal(compact.excludedItems[0].reason, "No matched SKU");
  assert.equal(compact.changes.price, JSON.stringify({ before: "11.00", after: "12.50" }));
  assert.deepEqual(compact.writeRequests, ["EDIT_PRODUCT_PRICE"]);
});

test("compactCommandResponse rejects invalid ids and bounds large payloads", () => {
  assert.equal(compactCommandResponse(command({ commandId: "not-an-id" })), null);
  assert.equal(compactCommandResponse(command({ commandId: "../../etc/passwd" })), null);
  assert.equal(compactCommandResponse(null), null);

  const compact = compactCommandResponse(command({
    summary: "x".repeat(5000),
    items: Array.from({ length: 250 }, (_, index) => ({
      id: index,
      name: `Item ${index}`,
      after: 10 + index,
    })),
    excludedItems: Array.from({ length: 250 }, () => ({ reason: "r" })),
    changes: Object.fromEntries(Array.from({ length: 200 }, (_, index) => [`field${index}`, index])),
    writeRequests: Array.from({ length: 50 }, (_, index) => `request-${index}`),
  }));
  assert.equal(compact.summary.length, 2000);
  assert.equal(compact.items.length, COMMAND_MAX_ITEMS);
  assert.equal(compact.excludedItems.length, 100);
  assert.equal(Object.keys(compact.changes).length, 80);
  assert.equal(compact.writeRequests.length, 20);
  assert.equal(formatCommandValue(10), "10");
  assert.equal(formatCommandValue("x".repeat(600)).length, 600);
  assert.equal(formatCommandValue(false), "false");
});

test("expired previews cannot be confirmed or cancelled", () => {
  const past = new Date(Date.now() - 60_000).toISOString();
  const expired = compactCommandResponse(command({ expiresAt: past }));
  assert.equal(effectiveCommandStatus(expired), "EXPIRED");
  assert.equal(commandCanCancel(expired), false);
  assert.equal(commandRequiresConfirmation(expired), false);

  const live = compactCommandResponse(command());
  assert.equal(effectiveCommandStatus(live), "PREVIEWED");
  assert.equal(commandCanCancel(live), true);
  assert.equal(commandRequiresConfirmation(live), true);
  assert.equal(commandRequiresConfirmation(compactCommandResponse(command({ requiresConfirmation: false }))), false);
  assert.equal(commandRequiresConfirmation(compactCommandResponse(command({ status: "APPLIED" }))), false);
  assert.equal(commandCanCancel(compactCommandResponse(command({ status: "CANCELLED" }))), false);
});

test("replenishment previews are labelled from type and excluded reasons are joined", () => {
  const replenishment = compactCommandResponse(command({
    type: "PREVIEW_REPLENISHMENT",
    items: [{ name: "Peroni", before: 2, after: 24, reason: "Below cover" }],
    excludedItems: [{ reason: "No supplier" }, { reason: "Discontinued" }],
  }));
  assert.equal(commandIsReplenishment(replenishment), true);
  assert.equal(commandIsReplenishment(compactCommandResponse(command())), false);
  assert.equal(commandExcludedReason(replenishment), "No supplier; Discontinued");
});

test("command errors use the server message or a safe bilingual fallback", () => {
  assert.match(commandErrorText(new OrithosApiError("modify unsupported", { code: 42220 }), "parse", "zh"), /修改指令|修改/);
  assert.match(commandErrorText(new OrithosApiError("modify unsupported", { code: 42220 }), "parse", "en"), /supported change command/i);
  assert.match(commandErrorText(new OrithosApiError("busy", { code: 50320 }), "parse", "en"), /temporarily unavailable/i);
  assert.match(commandErrorText(new OrithosApiError("busy", { code: 50320 }), "parse", "zh"), /暂时不可用/);
  assert.equal(commandErrorText(new OrithosApiError("Preview expired", { code: 40901 }), "confirm", "en"), "Preview expired");
  assert.equal(commandErrorText(null, "confirm", "en"), "The change could not be confirmed.");
  assert.equal(commandErrorText(null, "cancel", "en"), "Could not cancel this preview.");
  assert.equal(commandErrorText(null, "parse", "en"), "The change request could not be prepared.");
});

test("parseCommand uses the web command endpoint, payload and bearer session", async () => {
  const calls = [];
  const parsed = await parseCommand(SESSION, { text: "  Update product price to 20  ", threadId: "thread-7" }, {
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      return jsonResponse({ code: 0, message: "ok", data: command() });
    },
  });
  assert.equal(calls.length, 1);
  assert.equal(calls[0].url, "https://skr.orithos.com.au/api/ai/commands/parse");
  assert.equal(calls[0].init.method, "POST");
  assert.equal(calls[0].init.headers.Authorization, "Bearer token-1");
  assert.equal(calls[0].init.headers["Content-Type"], "application/json");
  assert.equal(calls[0].init.credentials, "omit");
  assert.deepEqual(JSON.parse(calls[0].init.body), {
    text: "Update product price to 20",
    surface: "browser_extension",
    threadId: "thread-7",
  });
  assert.equal(parsed.commandId, COMMAND_ID);
});

test("parseCommand rejects empty input before any network request", async () => {
  let called = false;
  await assert.rejects(
    parseCommand(SESSION, { text: "   " }, { fetchImpl: async () => { called = true; } }),
    (error) => error.kind === "invalid",
  );
  assert.equal(called, false);
  assert.equal(isCommandId("x"), false);
  assert.equal(isCommandId(COMMAND_ID), true);
});

test("confirmCommand posts the confirmation text, mode and expected version", async () => {
  const calls = [];
  const confirmed = await confirmCommand(SESSION, {
    commandId: COMMAND_ID,
    confirmationText: "  确认修改  ",
    confirmationMode: "TEXT",
    expectedVersion: "2026-12-30T00:00:00Z|3",
  }, {
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      return jsonResponse({ code: 0, message: "ok", data: command({ status: "APPLIED", requiresConfirmation: false }) });
    },
  });
  assert.equal(calls[0].url, `https://skr.orithos.com.au/api/ai/commands/${COMMAND_ID}/confirm`);
  assert.equal(calls[0].init.method, "POST");
  assert.equal(calls[0].init.headers.Authorization, "Bearer token-1");
  assert.deepEqual(JSON.parse(calls[0].init.body), {
    confirmationText: "确认修改",
    confirmationMode: "TEXT",
    expectedVersion: "2026-12-30T00:00:00Z|3",
  });
  assert.equal(confirmed.status, "APPLIED");
});

test("confirmCommand rejects an invalid id before any network request", async () => {
  let called = false;
  await assert.rejects(
    confirmCommand(SESSION, { commandId: "../x", confirmationText: "confirm" }, {
      fetchImpl: async () => {
        called = true;
        return jsonResponse({ code: 0, message: "ok", data: command() });
      },
    }),
    (error) => error.kind === "invalid",
  );
  assert.equal(called, false);
});

test("cancelCommand posts to the cancel endpoint and requires a valid envelope", async () => {
  const calls = [];
  await cancelCommand(SESSION, COMMAND_ID, {
    fetchImpl: async (url, init) => {
      calls.push({ url, init });
      return jsonResponse({ code: 0, message: "ok", data: command({ status: "CANCELLED", requiresConfirmation: false }) });
    },
  });
  assert.equal(calls[0].url, `https://skr.orithos.com.au/api/ai/commands/${COMMAND_ID}/cancel`);
  assert.deepEqual(JSON.parse(calls[0].init.body), {});

  await assert.rejects(
    cancelCommand(SESSION, COMMAND_ID, {
      fetchImpl: async () => jsonResponse({ code: 0, message: "ok", data: { status: "CANCELLED" } }),
    }),
    (error) => error.kind === "server",
  );
});

test("command API surfaces the server error message and code", async () => {
  await assert.rejects(
    parseCommand(SESSION, { text: "Update product price to 20" }, {
      fetchImpl: async () => jsonResponse({ code: 42220, message: "modify unsupported", data: null }, { status: 422 }),
    }),
    (error) => error instanceof OrithosApiError && error.code === 42220 && /modify unsupported/.test(error.message),
  );
});
