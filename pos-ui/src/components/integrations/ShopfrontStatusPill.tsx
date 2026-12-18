import { LoaderCircle } from "lucide-react";
import { statusDotClass, statusToneClass, type StatusTone } from "./shopfront-display";

export function ShopfrontStatusPill({
  label,
  tone,
  spinning = false,
  size = "sm",
}: {
  label: string;
  tone: StatusTone;
  spinning?: boolean;
  size?: "sm" | "md";
}) {
  const sizeClass = size === "md"
    ? "gap-2 px-3 py-1.5 text-sm"
    : "gap-1.5 px-2.5 py-1 text-xs";
  return (
    <span
      className={`inline-flex shrink-0 items-center rounded-full border font-medium leading-none ${sizeClass} ${statusToneClass(tone)}`}
    >
      {spinning
        ? <LoaderCircle size={12} className="animate-spin" aria-hidden="true" />
        : <span className={`size-1.5 rounded-full ${statusDotClass(tone)}`} aria-hidden="true" />}
      {label}
    </span>
  );
}
