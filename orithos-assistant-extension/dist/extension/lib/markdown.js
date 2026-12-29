const INLINE_PATTERN = /(\*\*([^*\n]+)\*\*|__([^_\n]+)__|`([^`\n]+)`|\*([^*\n]+)\*|_([^_\n]+)_|\[([^\]\n]+)\]\(([^)\s]+)\))/g;

function isAllowedLink(url, base) {
  try {
    const parsed = url.startsWith("/") && !url.startsWith("//")
      ? new URL(url, base)
      : new URL(url);
    if (parsed.protocol !== "https:") return false;
    return parsed.hostname === "orithos.com.au" || parsed.hostname.endsWith(".orithos.com.au");
  } catch {
    return false;
  }
}

function appendInline(parent, text, doc, base) {
  if (!text) return;
  let lastIndex = 0;
  for (const match of text.matchAll(INLINE_PATTERN)) {
    const index = match.index ?? 0;
    if (index > lastIndex) parent.append(doc.createTextNode(text.slice(lastIndex, index)));
    const raw = match[0];
    if (match[2] !== undefined || match[3] !== undefined) {
      const strong = doc.createElement("strong");
      appendInline(strong, match[2] ?? match[3], doc, base);
      parent.append(strong);
    } else if (match[4] !== undefined) {
      parent.append(doc.createElement("code")).textContent = match[4];
    } else if (match[5] !== undefined || match[6] !== undefined) {
      const em = doc.createElement("em");
      appendInline(em, match[5] ?? match[6], doc, base);
      parent.append(em);
    } else if (match[7] !== undefined) {
      const label = match[7];
      const href = match[8];
      if (isAllowedLink(href, base)) {
        const anchor = doc.createElement("a");
        anchor.href = href.startsWith("/") && !href.startsWith("//") ? new URL(href, base).href : href;
        anchor.target = "_blank";
        anchor.rel = "noopener noreferrer";
        appendInline(anchor, label, doc, base);
        parent.append(anchor);
      } else {
        appendInline(parent, label, doc, base);
      }
    } else {
      parent.append(doc.createTextNode(raw));
    }
    lastIndex = index + raw.length;
  }
  if (lastIndex < text.length) parent.append(doc.createTextNode(text.slice(lastIndex)));
}

function isBlockStart(line) {
  return /^\s*(#{1,4})\s+/.test(line)
    || /^\s*([-*+•])\s+/.test(line)
    || /^\s*\d+[.)]\s+/.test(line)
    || /^\s*>\s?/.test(line)
    || /^\s*(```|~~~)/.test(line)
    || /^\s*([-*_])\s*\1\s*\1[\s\-*_]*$/.test(line);
}

/**
 * A deliberately small, DOM-based Markdown renderer.
 * It never assigns assistant text through innerHTML, and only links to Orithos hosts.
 */
export function renderMarkdown(target, text, { base = "https://orithos.com.au/", doc = target.ownerDocument } = {}) {
  target.replaceChildren();
  const lines = String(text || "").replace(/\r\n?/g, "\n").split("\n");
  let i = 0;
  let paragraph = [];
  let list = null;
  let listType = "";

  const flushParagraph = () => {
    if (!paragraph.length) return;
    const p = doc.createElement("p");
    paragraph.forEach((line, index) => {
      if (index) p.append(doc.createElement("br"));
      appendInline(p, line.trim(), doc, base);
    });
    target.append(p);
    paragraph = [];
  };
  const flushList = () => {
    if (!list) return;
    target.append(list);
    list = null;
    listType = "";
  };
  const flush = () => {
    flushParagraph();
    flushList();
  };

  while (i < lines.length) {
    const line = lines[i];

    const fence = line.match(/^\s*(```|~~~)\s*([\w-]*)\s*$/);
    if (fence) {
      flush();
      const marker = fence[1];
      const codeLines = [];
      i += 1;
      while (i < lines.length && !new RegExp(`^\\s*${marker}\\s*$`).test(lines[i])) {
        codeLines.push(lines[i]);
        i += 1;
      }
      i += 1;
      const pre = doc.createElement("pre");
      const code = doc.createElement("code");
      code.textContent = codeLines.join("\n");
      pre.append(code);
      target.append(pre);
      continue;
    }

    if (!line.trim()) {
      flush();
      i += 1;
      continue;
    }

    const heading = line.match(/^\s*(#{1,4})\s+(.+?)\s*#*\s*$/);
    if (heading) {
      flush();
      const level = Math.min(4, heading[1].length);
      const h = doc.createElement(level === 1 ? "h3" : `h${Math.min(6, level + 1)}`);
      appendInline(h, heading[2], doc, base);
      target.append(h);
      i += 1;
      continue;
    }

    if (/^\s*([-*_])\s*\1\s*\1[\s\-*_]*$/.test(line)) {
      flush();
      target.append(doc.createElement("hr"));
      i += 1;
      continue;
    }

    const quote = line.match(/^\s*>\s?(.*)$/);
    if (quote) {
      flush();
      const blockquote = doc.createElement("blockquote");
      const p = doc.createElement("p");
      appendInline(p, quote[1], doc, base);
      blockquote.append(p);
      target.append(blockquote);
      i += 1;
      continue;
    }

    const unordered = line.match(/^\s*[-*+•]\s+(.+)$/);
    const ordered = line.match(/^\s*\d+[.)]\s+(.+)$/);
    if (unordered || ordered) {
      flushParagraph();
      const wanted = unordered ? "ul" : "ol";
      if (listType !== wanted) {
        flushList();
        list = doc.createElement(wanted);
        listType = wanted;
      }
      const li = doc.createElement("li");
      appendInline(li, (unordered || ordered)[1], doc, base);
      list.append(li);
      i += 1;
      continue;
    }

    if (list && !isBlockStart(line)) {
      // Lazy continuation line for a list item.
      list.lastElementChild?.append(" ");
      appendInline(list.lastElementChild || list, line.trim(), doc, base);
      i += 1;
      continue;
    }

    flushList();
    paragraph.push(line);
    i += 1;
  }
  flush();
  return target;
}
