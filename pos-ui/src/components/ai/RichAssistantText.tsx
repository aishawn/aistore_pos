"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import { Check, Copy } from "lucide-react";
import {
  parseAssistantMarkdown,
  parseInlineMarkdown,
  type MarkdownBlock,
  type MarkdownInline,
} from "@/lib/assistant-rich-text";
import { formatAssistantReportTableCell } from "@/lib/assistant-provenance";
import { cn } from "@/lib/utils";

function InlineNodes({ nodes }: { nodes: MarkdownInline[] }) {
  return (
    <>
      {nodes.map((node, index) => {
        if (node.type === "text") return <span key={index}>{node.text}</span>;
        if (node.type === "break") return <br key={index} />;
        if (node.type === "strong") {
          return (
            <strong key={index} className="font-semibold text-[var(--ai-ink-strong,var(--oh-text))]">
              <InlineNodes nodes={node.children} />
            </strong>
          );
        }
        if (node.type === "emphasis") {
          return <em key={index} className="italic"><InlineNodes nodes={node.children} /></em>;
        }
        if (node.type === "strike") {
          return <del key={index} className="text-[var(--ai-ink-soft,var(--oh-text-secondary))]"><InlineNodes nodes={node.children} /></del>;
        }
        if (node.type === "code") {
          return (
            <code
              key={index}
              className="rounded-md border border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface-soft,var(--oh-surface-muted))] px-1.5 py-0.5 font-mono text-[0.88em] text-[var(--ai-ink-strong,var(--oh-text))]"
            >
              {node.text}
            </code>
          );
        }
        if (node.type === "link") {
          return (
            <a
              key={index}
              href={node.href}
              {...(node.external ? { target: "_blank", rel: "noopener noreferrer" } : {})}
              className="font-medium text-[var(--ai-accent,var(--oh-primary))] underline decoration-[color:var(--ai-line-strong,var(--oh-border-strong))] underline-offset-[3px] transition-colors hover:decoration-current motion-reduce:transition-none"
            >
              <InlineNodes nodes={node.children} />
            </a>
          );
        }
        return (
          <span key={index} className="my-2 block max-w-full">
            <a
              href={node.src}
              target="_blank"
              rel="noopener noreferrer"
              className="block w-fit max-w-full overflow-hidden rounded-xl border border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface-soft,var(--oh-surface-muted))]"
            >
              {/* Markdown can link arbitrary safe remote images, which Next Image cannot allow-list ahead of time. */}
              {/* eslint-disable-next-line @next/next/no-img-element */}
              <img
                src={node.src}
                alt={node.alt}
                loading="lazy"
                decoding="async"
                referrerPolicy="no-referrer"
                className="block h-auto max-h-[360px] w-auto max-w-full object-contain"
              />
            </a>
            {node.alt && node.alt !== "Image" ? (
              <span className="mt-1 block text-[12px] leading-5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                {node.alt}
              </span>
            ) : null}
          </span>
        );
      })}
    </>
  );
}

function RichCodeBlock({ code, language, chinese }: { code: string; language: string | null; chinese: boolean }) {
  const [state, setState] = useState<"idle" | "copied" | "error">("idle");
  const resetRef = useRef<number | null>(null);
  useEffect(() => () => {
    if (resetRef.current !== null) window.clearTimeout(resetRef.current);
  }, []);
  async function copy() {
    try {
      await navigator.clipboard.writeText(code);
      setState("copied");
    } catch {
      setState("error");
    }
    if (resetRef.current !== null) window.clearTimeout(resetRef.current);
    resetRef.current = window.setTimeout(() => setState("idle"), 1800);
  }
  return (
    <div className="overflow-hidden rounded-xl border border-[var(--ai-line,var(--oh-border))] bg-[var(--ai-surface-soft,var(--oh-surface-muted))]">
      <div className="flex min-h-10 items-center justify-between gap-3 border-b border-[var(--ai-line,var(--oh-border))] px-3">
        <span className="text-[11px] font-medium uppercase tracking-[0.08em] text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
          {language || (chinese ? "代码" : "Code")}
        </span>
        <button
          type="button"
          onClick={() => void copy()}
          aria-label={chinese ? "复制代码" : "Copy code"}
          className="inline-flex min-h-9 cursor-pointer items-center gap-1.5 rounded-md px-1.5 text-[12px] font-medium text-[var(--ai-ink-soft,var(--oh-text-secondary))] outline-none transition-colors hover:text-[var(--ai-accent,var(--oh-primary))] focus-visible:ring-2 focus-visible:ring-[var(--ai-focus,var(--brand-focus))] motion-reduce:transition-none"
        >
          {state === "copied" ? <Check size={13} aria-hidden="true" /> : <Copy size={13} aria-hidden="true" />}
          {state === "copied" ? (chinese ? "已复制" : "Copied") : state === "error" ? (chinese ? "复制失败" : "Copy failed") : (chinese ? "复制" : "Copy")}
        </button>
      </div>
      <pre className="overflow-x-auto p-3.5 text-[12.5px] leading-[1.65] text-[var(--ai-ink-strong,var(--oh-text))]">
        <code className="font-mono">{code}</code>
      </pre>
    </div>
  );
}

function RichBlock({
  block,
  chinese,
  timeZone,
}: {
  block: MarkdownBlock;
  chinese: boolean;
  timeZone?: string | null;
}) {
  if (block.type === "paragraph") {
    return (
      <p className="break-words text-[var(--ai-ink,var(--oh-text))] [overflow-wrap:anywhere]">
        <InlineNodes nodes={parseInlineMarkdown(block.text)} />
      </p>
    );
  }
  if (block.type === "heading") {
    const Tag = block.level <= 2 ? "h3" : block.level <= 4 ? "h4" : "h5";
    return (
      <Tag
        className={cn(
          "font-semibold leading-snug tracking-[-0.015em] text-[var(--ai-ink-strong,var(--oh-text))]",
          block.level <= 2 ? "text-[18px]" : block.level <= 4 ? "text-[15px]" : "text-[14px]",
        )}
      >
        <InlineNodes nodes={parseInlineMarkdown(block.text)} />
      </Tag>
    );
  }
  if (block.type === "divider") {
    return <hr className="border-0 border-t border-[var(--ai-line,var(--oh-border))]" />;
  }
  if (block.type === "blockquote") {
    return (
      <blockquote className="rounded-r-xl border-l-[3px] border-[var(--ai-accent,var(--oh-primary))] bg-[var(--ai-accent-soft,var(--oh-orange-light))] px-3.5 py-2.5 text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
        <div className="space-y-2">
          {block.blocks.map((child, index) => (
            <RichBlock key={index} block={child} chinese={chinese} timeZone={timeZone} />
          ))}
        </div>
      </blockquote>
    );
  }
  if (block.type === "code") {
    return <RichCodeBlock code={block.code} language={block.language} chinese={chinese} />;
  }
  if (block.type === "list") {
    return (
      <ul className="space-y-1.5">
        {block.items.map((item, index) => {
          const ordered = /^\d/.test(item.marker);
          return (
            <li
              key={index}
              className="flex min-w-0 items-start gap-2.5 leading-[1.7] text-[var(--ai-ink,var(--oh-text))]"
              style={{ marginLeft: item.level * 20 }}
            >
              {ordered ? (
                <span className="min-w-5 shrink-0 pt-px text-right text-[13px] font-medium tabular-nums text-[var(--ai-ink-soft,var(--oh-text-secondary))]">
                  {item.marker}
                </span>
              ) : (
                <span className="flex h-[1.7em] w-5 shrink-0 items-center justify-center" aria-hidden="true">
                  <span className={cn("block h-1.5 w-1.5 rounded-full bg-[var(--ai-accent,var(--oh-primary))]", item.level > 0 && "h-1 w-1 opacity-70")} />
                </span>
              )}
              <span className="min-w-0 flex-1 break-words [overflow-wrap:anywhere]">
                <InlineNodes nodes={parseInlineMarkdown(item.text)} />
              </span>
            </li>
          );
        })}
      </ul>
    );
  }
  if (block.type === "table") {
    return (
      <div
        role="region"
        tabIndex={0}
        aria-label={chinese ? "数据表格，可横向滚动" : "Data table, scroll horizontally"}
        className="max-w-full overflow-x-auto rounded-xl border border-[var(--ai-line,var(--oh-border))] outline-none focus-visible:ring-2 focus-visible:ring-[var(--ai-focus,var(--brand-focus))]"
      >
        <table className="w-full min-w-[360px] border-collapse text-left text-[13px] leading-5">
          <thead className="bg-[var(--ai-surface-soft,var(--oh-surface-muted))]">
            <tr>
              {block.header.map((cell, index) => (
                <th
                  key={index}
                  scope="col"
                  style={{ textAlign: block.align[index] ?? "left" }}
                  className="whitespace-nowrap border-b border-[var(--ai-line,var(--oh-border))] px-3 py-2 font-semibold text-[var(--ai-ink-strong,var(--oh-text))]"
                >
                  <InlineNodes nodes={parseInlineMarkdown(formatAssistantReportTableCell(cell, chinese, timeZone))} />
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {block.rows.map((row, rowIndex) => (
              <tr key={rowIndex} className="[&:not(:last-child)]:border-b [&:not(:last-child)]:border-[var(--ai-line,var(--oh-border))]">
                {block.header.map((_, cellIndex) => (
                  <td
                    key={cellIndex}
                    style={{ textAlign: block.align[cellIndex] ?? "left" }}
                    className="px-3 py-2 align-top text-[var(--ai-ink,var(--oh-text))]"
                  >
                    <InlineNodes nodes={parseInlineMarkdown(formatAssistantReportTableCell(row[cellIndex] ?? "", chinese, timeZone))} />
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    );
  }
  return null;
}

/**
 * Safe, styled Markdown for the assistant's free-form replies.
 * It never uses dangerouslySetInnerHTML; unrecognized syntax is shown as plain text.
 */
export function RichAssistantText({
  text,
  className,
  chinese,
  timeZone,
}: {
  text: string;
  className?: string;
  chinese?: boolean;
  timeZone?: string | null;
}) {
  const blocks = useMemo(() => parseAssistantMarkdown(text), [text]);
  const isChinese = chinese ?? /[\u3400-\u9fff]/.test(text);
  if (!blocks.length) return null;
  return (
    <div
      data-assistant-rich-text
      className={cn(
        "ai-rich-text min-w-0 max-w-full break-words text-[14px] leading-[1.72] text-[var(--ai-ink,var(--oh-text))] [overflow-wrap:anywhere]",
        className,
      )}
    >
      {blocks.map((block, index) => (
        <div key={index} className="mt-3.5 first:mt-0">
          <RichBlock block={block} chinese={isChinese} timeZone={timeZone} />
        </div>
      ))}
    </div>
  );
}
