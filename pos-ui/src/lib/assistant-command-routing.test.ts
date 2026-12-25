import { test } from "node:test";
import assert from "node:assert/strict";
import { expiryReviewDateTypeForQuestion, expiryReviewStatusForQuestion, looksLikeAssistantWriteCommand } from "./assistant-command-routing.ts";

test("read-only replenishment questions do not enter the command parser", () => {
  for (const question of [
    "Show replenishment suggestions with results",
    "Show replenishment suggestions with no results",
    "Retry replenishment suggestions after a service error",
    "What should I restock?",
    "哪些商品需要补货",
    "展示补货建议",
  ]) assert.equal(looksLikeAssistantWriteCommand(question), false, question);
});

test("explicit replenishment writes and other edits still enter command preview", () => {
  for (const question of [
    "Restock beer to 30",
    "把红酒补货到 12",
    "Update product price to 20",
    "Change customer phone to 0412000000",
  ]) assert.equal(looksLikeAssistantWriteCommand(question), true, question);
});

test("expiry review recognises scoped English and Chinese questions", () => {
  for (const question of [
    "Which batches are expiring soon?",
    "Which products have a use-by date within the next 14 days?",
    "Which items have a best-before date within the next 7 days?",
    "Open expiry review.",
    "What stock expires soon?",
    "Show expired products",
    "哪些批次快到期？",
    "哪些商品临期",
    "临期商品有哪些",
    "查看临期商品",
  ]) {
    assert.notEqual(expiryReviewStatusForQuestion(question), null, question);
  }
  for (const question of [
    "Update the expiry date",
    "Which contracts are expiring soon?",
    "What does a use-by date mean?",
    "Which contracts have a use-by date within the next 14 days?",
    "Show expired products and remove them",
    "把临期商品下架",
    "查询库存 苹果",
  ]) {
    assert.equal(expiryReviewStatusForQuestion(question), null, question);
  }
});

test("read-only customer, price-history and update questions never enter the write command parser", () => {
  for (const question of [
    "列出最近购买的客户手机号和邮箱",
    "最近购买过商品的顾客手机号和邮箱是什么？",
    "哪些客户有邮箱？",
    "给我所有客户的手机号",
    "查询客户邮箱",
    "Show customers with phone and email",
    "List customer phone numbers and emails",
    "Customers without email",
    "哪些商品最近更新过？",
    "查询最近修改过的价格",
    "Show product price change history",
    "Which products had a price change yesterday?",
    "How many customers updated their email?",
    "列出待更新的价格",
    "哪些价格需要更新？",
    "Did the supplier update the price?",
    "把最近购买的客户手机号列出来",
    "把昨天销售额按天列出来",
  ]) assert.equal(looksLikeAssistantWriteCommand(question), false, question);
});

test("explicit imperative edits still enter command preview", () => {
  for (const question of [
    "Update product price to 20",
    "Change customer phone to 0412000000",
    "Rename the product Peroni to Peroni Zero",
    "Increase beer price by 10%",
    "Set the price of Amstel to 24.99",
    "修改客户张三的邮箱为zhang@example.com",
    "更新商品Peroni的售价为12.50",
    "把商品Peroni改名为Peroni Zero",
    "把红酒补货到 12",
    "把这款商品的价格改成 25",
  ]) assert.equal(looksLikeAssistantWriteCommand(question), true, question);
});

test("expiry questions open the matching review filter", () => {
  for (const [question, expected] of [
    ["Open expiry review.", "all"],
    ["Which products have a use-by date within the next 14 days?", "upcoming"],
    ["Which items have a best-before date within the next 7 days?", "upcoming"],
    ["What stock expires soon?", "upcoming"],
    ["临期商品有哪些？", "upcoming"],
    ["Show expired products", "expired"],
    ["哪些商品已过期", "expired"],
    ["Show expired products and remove them", null],
  ] as const) {
    assert.equal(expiryReviewStatusForQuestion(question), expected, question);
  }
});

test("date-label questions keep use-by and best-before batches separate", () => {
  assert.equal(expiryReviewDateTypeForQuestion("Which products have a use-by date within the next 14 days?"), "USE_BY");
  assert.equal(expiryReviewDateTypeForQuestion("Which items have a best-before date within the next 7 days?"), "BEST_BEFORE");
  assert.equal(expiryReviewDateTypeForQuestion("Which batches are expiring soon?"), null);
});
