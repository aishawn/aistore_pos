/**
 * Small, dependency-free Markdown reader for assistant answers.
 * It produces an AST only — raw HTML is never interpreted or injected.
 */

export type MarkdownInline =
  | { type: "text"; text: string }
  | { type: "break" }
  | { type: "strong"; children: MarkdownInline[] }
  | { type: "emphasis"; children: MarkdownInline[] }
  | { type: "strike"; children: MarkdownInline[] }
  | { type: "code"; text: string }
  | { type: "link"; href: string; external: boolean; children: MarkdownInline[] }
  | { type: "image"; src: string; alt: string };

export type MarkdownListItem = {
  text: string;
  level: number;
  marker: string;
};

export type MarkdownBlock =
  | { type: "heading"; level: number; text: string }
  | { type: "paragraph"; text: string }
  | { type: "list"; items: MarkdownListItem[] }
  | { type: "blockquote"; blocks: MarkdownBlock[] }
  | { type: "code"; language: string | null; code: string }
  | { type: "table"; align: Array<"left" | "center" | "right" | null>; header: string[]; rows: string[][] }
  | { type: "divider" };

export function isSafeMarkdownUrl(value: string, image = false): boolean {
  const url = value.trim();
  if (!url || /[\u0000-\u0020\\]/.test(url) || url.startsWith("//")) return false;
  if (url.startsWith("/")) return /\/(?:[^\s]*)$/.test(url) && !/^\/\s/.test(url);
  if (/^https?:\/\//i.test(url)) return true;
  return !image && /^(?:mailto:|tel:)/i.test(url);
}

function pushText(nodes: MarkdownInline[], text: string) {
  if (!text) return;
  const last = nodes[nodes.length - 1];
  if (last?.type === "text") last.text += text;
  else nodes.push({ type: "text", text });
}

function parseLabeledLink(input: string, start: number): { image: boolean; label: string; url: string; end: number } | null {
  const image = input[start] === "!" && input[start + 1] === "[";
  if (!image && input[start] !== "[") return null;
  const labelStart = start + (image ? 2 : 1);
  const labelEnd = input.indexOf("]", labelStart);
  if (labelEnd < 0 || input[labelEnd + 1] !== "(") return null;
  let depth = 1;
  let cursor = labelEnd + 2;
  for (; cursor < input.length; cursor += 1) {
    const char = input[cursor];
    if (char === "(") depth += 1;
    else if (char === ")") {
      depth -= 1;
      if (depth === 0) break;
    } else if (char === "\n") {
      return null;
    }
  }
  if (depth !== 0) return null;
  const destination = input.slice(labelEnd + 2, cursor).trim().split(/\s+/)[0] ?? "";
  if (!destination) return null;
  return { image, label: input.slice(labelStart, labelEnd), url: destination, end: cursor + 1 };
}

export function parseInlineMarkdown(input: string): MarkdownInline[] {
  const nodes: MarkdownInline[] = [];
  let index = 0;
  let plain = "";
  const flush = () => {
    pushText(nodes, plain);
    plain = "";
  };

  while (index < input.length) {
    const char = input[index];
    if (char === "\n") {
      flush();
      nodes.push({ type: "break" });
      index += 1;
      continue;
    }

    if (char === "`") {
      let ticks = 1;
      while (input[index + ticks] === "`") ticks += 1;
      const delimiter = "`".repeat(ticks);
      const closing = input.indexOf(delimiter, index + ticks);
      if (closing > index + ticks) {
        flush();
        nodes.push({ type: "code", text: input.slice(index + ticks, closing) });
        index = closing + ticks;
        continue;
      }
    }

    if (char === "[" || (char === "!" && input[index + 1] === "[")) {
      const link = parseLabeledLink(input, index);
      if (link) {
        flush();
        if (link.image) {
          if (isSafeMarkdownUrl(link.url, true)) nodes.push({ type: "image", src: link.url, alt: link.label || "Image" });
          else pushText(nodes, input.slice(index, link.end));
        } else if (isSafeMarkdownUrl(link.url)) {
          nodes.push({
            type: "link",
            href: link.url,
            external: /^https?:\/\//i.test(link.url),
            children: parseInlineMarkdown(link.label),
          });
        } else {
          pushText(nodes, input.slice(index, link.end));
        }
        index = link.end;
        continue;
      }
    }

    if (input.startsWith("**", index) || input.startsWith("__", index)) {
      const delimiter = input.slice(index, index + 2);
      const closing = input.indexOf(delimiter, index + 2);
      if (closing > index + 2) {
        flush();
        nodes.push({ type: "strong", children: parseInlineMarkdown(input.slice(index + 2, closing)) });
        index = closing + 2;
        continue;
      }
    }

    if (char === "*" && input[index + 1] && !/\s/.test(input[index + 1])) {
      let closing = index + 2;
      while (closing < input.length) {
        if (input[closing] === "*" && input[closing + 1] !== "*" && !/\s/.test(input[closing - 1])) break;
        closing += 1;
      }
      if (closing < input.length) {
        flush();
        nodes.push({ type: "emphasis", children: parseInlineMarkdown(input.slice(index + 1, closing)) });
        index = closing + 1;
        continue;
      }
    }

    if (input.startsWith("~~", index)) {
      const closing = input.indexOf("~~", index + 2);
      if (closing > index + 2) {
        flush();
        nodes.push({ type: "strike", children: parseInlineMarkdown(input.slice(index + 2, closing)) });
        index = closing + 2;
        continue;
      }
    }

    plain += char;
    index += 1;
  }
  flush();
  return nodes;
}

function tableCells(line: string): string[] {
  let text = line.trim();
  if (text.startsWith("|")) text = text.slice(1);
  if (text.endsWith("|") && !text.endsWith("\\|")) text = text.slice(0, -1);
  return text
    .replaceAll("\\|", "\u0000")
    .split("|")
    .map((cell) => cell.replaceAll("\u0000", "|").trim());
}

function tableSeparator(line: string): Array<"left" | "center" | "right" | null> | null {
  const cells = tableCells(line);
  if (!cells.length || !cells.every((cell) => /^:?-{3,}:?$/.test(cell))) return null;
  return cells.map((cell) => {
    const left = cell.startsWith(":");
    const right = cell.endsWith(":");
    if (left && right) return "center";
    if (right) return "right";
    return left ? "left" : null;
  });
}

const LIST_LINE = /^(\s*)([-*+•·]|\d+[.)])\s+(.*)$/;
const FENCE_LINE = /^\s*```\s*([\w.+#-]*)\s*$/;

function isBlockStart(lines: string[], index: number): boolean {
  const line = lines[index];
  if (!line.trim()) return true;
  if (FENCE_LINE.test(line) || /^#{1,6}\s+/.test(line) || /^\s*>/.test(line) || LIST_LINE.test(line)) return true;
  if (/^\s*(?:---+|___+|\*\*\*+)\s*$/.test(line)) return true;
  return line.includes("|") && index + 1 < lines.length && tableSeparator(lines[index + 1]) !== null;
}

export function parseAssistantMarkdown(raw: string): MarkdownBlock[] {
  const lines = raw.replace(/\r\n?/g, "\n").split("\n");
  const blocks: MarkdownBlock[] = [];
  let index = 0;

  while (index < lines.length) {
    const line = lines[index];
    if (!line.trim()) {
      index += 1;
      continue;
    }

    const fence = FENCE_LINE.exec(line);
    if (fence) {
      const code: string[] = [];
      index += 1;
      while (index < lines.length && !/^\s*```\s*$/.test(lines[index])) {
        code.push(lines[index]);
        index += 1;
      }
      if (index < lines.length) index += 1;
      blocks.push({ type: "code", language: fence[1] || null, code: code.join("\n") });
      continue;
    }

    if (line.includes("|") && index + 1 < lines.length) {
      const align = tableSeparator(lines[index + 1]);
      if (align) {
        const header = tableCells(line);
        const rows: string[][] = [];
        index += 2;
        while (index < lines.length && lines[index].includes("|") && lines[index].trim()) {
          rows.push(tableCells(lines[index]));
          index += 1;
        }
        blocks.push({ type: "table", align, header, rows });
        continue;
      }
    }

    const heading = /^(#{1,6})\s+(.+?)\s*#*\s*$/.exec(line);
    if (heading) {
      blocks.push({ type: "heading", level: heading[1].length, text: heading[2] });
      index += 1;
      continue;
    }

    if (/^\s*(?:---+|___+|\*\*\*+)\s*$/.test(line)) {
      blocks.push({ type: "divider" });
      index += 1;
      continue;
    }

    if (/^\s*>/.test(line)) {
      const quote: string[] = [];
      while (index < lines.length && /^\s*>/.test(lines[index])) {
        quote.push(lines[index].replace(/^\s*>\s?/, ""));
        index += 1;
      }
      blocks.push({ type: "blockquote", blocks: parseAssistantMarkdown(quote.join("\n")) });
      continue;
    }

    if (LIST_LINE.test(line)) {
      const items: MarkdownListItem[] = [];
      while (index < lines.length) {
        const current = lines[index];
        const match = LIST_LINE.exec(current);
        if (!match) {
          if (!current.trim()) break;
          if (items.length && /^\s{2,}\S/.test(current) && !isBlockStart(lines, index)) {
            items[items.length - 1].text += `\n${current.trim()}`;
            index += 1;
            continue;
          }
          break;
        }
        const indentWidth = match[1].replaceAll("\t", "  ").length;
        items.push({
          level: Math.floor(indentWidth / 2),
          marker: match[2],
          text: match[3].trim(),
        });
        index += 1;
      }
      blocks.push({ type: "list", items });
      continue;
    }

    const paragraph: string[] = [line.trim()];
    index += 1;
    while (index < lines.length && lines[index].trim()) {
      const next = lines[index];
      if (FENCE_LINE.test(next) || /^#{1,6}\s+/.test(next) || /^\s*>/.test(next) || LIST_LINE.test(next)) break;
      if (next.includes("|") && index + 1 < lines.length && tableSeparator(lines[index + 1]) !== null) break;
      if (/^\s*(?:---+|___+|\*\*\*+)\s*$/.test(next)) break;
      paragraph.push(next.trim());
      index += 1;
    }
    blocks.push({ type: "paragraph", text: paragraph.join("\n") });
  }

  return blocks;
}

export function markdownPlainText(raw: string): string {
  const inlineText = (nodes: MarkdownInline[]): string => nodes.map((node) => {
    if (node.type === "text" || node.type === "code") return node.text;
    if (node.type === "break") return "\n";
    if (node.type === "image") return node.alt;
    return inlineText(node.children);
  }).join("");
  const blockText = (block: MarkdownBlock): string => {
    switch (block.type) {
      case "paragraph":
      case "heading":
        return inlineText(parseInlineMarkdown(block.text));
      case "list":
        return block.items.map((item) => `${"  ".repeat(item.level)}${item.marker} ${inlineText(parseInlineMarkdown(item.text))}`).join("\n");
      case "blockquote":
        return block.blocks.map(blockText).join("\n");
      case "code":
        return block.code;
      case "table":
        return [block.header, ...block.rows].map((row) => row.join("\t")).join("\n");
      case "divider":
        return "";
    }
  };
  return parseAssistantMarkdown(raw).map(blockText).join("\n\n");
}
