import assert from "node:assert/strict";
import test from "node:test";
import {
  isSafeMarkdownUrl,
  markdownPlainText,
  parseAssistantMarkdown,
  parseInlineMarkdown,
} from "./assistant-rich-text.ts";

test("renders structured Markdown blocks instead of showing raw syntax", () => {
  const blocks = parseAssistantMarkdown([
    "## 本周重点",
    "",
    "**营业额** 比上周增长 *6.2%*，详见 [完整报表](/reports/7)。",
    "",
    "- 第一项",
    "- 第二项",
    "",
    "1. 核对库存",
    "2. 审核订单",
    "",
    "> 数据仅供参考，请人工确认。",
    "",
    "| 指标 | 数值 |",
    "| :--- | ---: |",
    "| 营业额 | **A$1,200.00** |",
    "| 交易数 | 48 |",
    "",
    "```ts",
    "const total = 1200;",
    "```",
    "",
    "![门店图表](https://example.com/chart.png)",
    "",
    "---",
  ].join("\n"));
  assert.deepEqual(blocks.map((block) => block.type), ["heading", "paragraph", "list", "list", "blockquote", "table", "code", "paragraph", "divider"]);
  assert.deepEqual(blocks[0], { type: "heading", level: 2, text: "本周重点" });
  const firstList = blocks[2];
  assert.equal(firstList.type, "list");
  if (firstList.type === "list") {
    assert.deepEqual(firstList.items.map((item) => item.marker), ["-", "-"]);
    assert.equal(firstList.items[0].text, "第一项");
  }
  const table = blocks[5];
  assert.equal(table.type, "table");
  if (table.type === "table") {
    assert.deepEqual(table.header, ["指标", "数值"]);
    assert.deepEqual(table.align, ["left", "right"]);
    assert.deepEqual(table.rows, [["营业额", "**A$1,200.00**"], ["交易数", "48"]]);
  }
  assert.deepEqual(blocks[6], { type: "code", language: "ts", code: "const total = 1200;" });
  const imageParagraph = blocks[7];
  assert.equal(imageParagraph.type, "paragraph");
  if (imageParagraph.type === "paragraph") {
    assert.deepEqual(parseInlineMarkdown(imageParagraph.text), [
      { type: "image", src: "https://example.com/chart.png", alt: "门店图表" },
    ]);
  }
});

test("parses inline emphasis, code, links, images and line breaks", () => {
  const nodes = parseInlineMarkdown("**重点** 与 *趋势*、~~旧值~~、`SKU-1`、[报表](https://example.com/r)、![图](https://example.com/a.png)\n下一行");
  assert.equal(nodes[0].type, "strong");
  assert.deepEqual(nodes[1], { type: "text", text: " 与 " });
  assert.equal(nodes[2].type, "emphasis");
  assert.ok(nodes.some((node) => node.type === "strike"));
  assert.ok(nodes.some((node) => node.type === "code" && node.text === "SKU-1"));
  const link = nodes.find((node) => node.type === "link");
  assert.ok(link && link.type === "link");
  assert.equal(link.external, true);
  assert.equal(link.href, "https://example.com/r");
  assert.ok(nodes.some((node) => node.type === "image"));
  assert.ok(nodes.some((node) => node.type === "break"));
});

test("plain-text business bullets, numbered lists and tables become readable structures", () => {
  const blocks = parseAssistantMarkdown([
    "以下价格需要复核（目标净毛利约 30%）：",
    "",
    "• C/DRY 330ML — A$4.00（库存需复核）",
    "• CORONA — A$5.00（库存需复核）",
    "",
    "1. 第一步",
    "2. 第二步",
  ].join("\n"));
  assert.deepEqual(blocks.map((block) => block.type), ["paragraph", "list", "list"]);
  const list = blocks[1];
  assert.equal(list.type, "list");
  if (list.type === "list") assert.equal(list.items.length, 2);
  const numbered = blocks[2];
  assert.equal(numbered.type, "list");
  if (numbered.type === "list") assert.deepEqual(numbered.items.map((item) => item.marker), ["1.", "2."]);
});

test("nested lists and multi-line list items keep their hierarchy", () => {
  const blocks = parseAssistantMarkdown([
    "- 主步骤",
    "  补充说明",
    "  - 子步骤",
    "    继续说明",
    "- 下一步",
  ].join("\n"));
  const list = blocks[0];
  assert.equal(list.type, "list");
  if (list.type === "list") {
    assert.deepEqual(list.items.map((item) => item.level), [0, 1, 0]);
    assert.match(list.items[0].text, /补充说明/);
    assert.match(list.items[1].text, /继续说明/);
  }
});

test("unrecognized or unsafe markup stays literal text; raw HTML is never a block", () => {
  const raw = "[危险链接](javascript:alert(1)) <script>alert('x')</script> ![坏图](data:image/png;base64,abcd) **未闭合";
  const nodes = parseInlineMarkdown(raw);
  assert.equal(nodes.some((node) => node.type === "link" || node.type === "image"), false);
  assert.equal(nodes.some((node) => node.type === "strong"), false);
  const blocks = parseAssistantMarkdown(raw);
  assert.equal(blocks.every((block) => block.type === "paragraph"), true);
  assert.match(markdownPlainText(raw), /<script>alert\('x'\)<\/script>/);
  assert.equal(isSafeMarkdownUrl("javascript:alert(1)"), false);
  assert.equal(isSafeMarkdownUrl("data:text/html,x"), false);
  assert.equal(isSafeMarkdownUrl("//evil.example/x"), false);
  assert.equal(isSafeMarkdownUrl("/reports/1"), true);
  assert.equal(isSafeMarkdownUrl("https://example.com/x"), true);
  assert.equal(isSafeMarkdownUrl("mailto:store@example.com"), true);
  assert.equal(isSafeMarkdownUrl("mailto:store@example.com", true), false);
});

test("tables inside cells preserve escaped pipes and malformed fences do not crash", () => {
  const blocks = parseAssistantMarkdown("| 商品 | 说明 |\n| --- | --- |\n| A | 左侧 \\| 右侧 |\n\n```\nunfinished code");
  assert.equal(blocks[0].type, "table");
  if (blocks[0].type === "table") assert.deepEqual(blocks[0].rows[0], ["A", "左侧 | 右侧"]);
  assert.deepEqual(blocks[1], { type: "code", language: null, code: "unfinished code" });
});
