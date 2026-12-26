"use client";

import { useEffect, useId, useRef } from "react";
import { X } from "lucide-react";
import { cn } from "@/lib/utils";

export const PLATFORM_TIME_ZONE = "Australia/Melbourne";

function parsePlatformDate(value: string | null | undefined): Date | null {
  if (!value) return null;
  let normalized = value.trim();
  if (/^\d{4}-\d{2}-\d{2}$/.test(normalized)) normalized = `${normalized}T00:00:00Z`;
  else if (normalized.includes("T") && !/(?:Z|[+-]\d{2}:?\d{2})$/i.test(normalized)) normalized = `${normalized}Z`;
  const date = new Date(normalized);
  return Number.isNaN(date.getTime()) ? null : date;
}

export function formatPlatformDate(value: string | null | undefined): string {
  const date = parsePlatformDate(value);
  if (!date) return "—";
  return new Intl.DateTimeFormat("en-AU", {
    day: "numeric", month: "short", year: "numeric", timeZone: PLATFORM_TIME_ZONE,
  }).format(date);
}

export function formatPlatformDateTime(value: string | null | undefined): string {
  const date = parsePlatformDate(value);
  if (!date) return "—";
  return new Intl.DateTimeFormat("en-AU", {
    day: "numeric", month: "short", year: "numeric",
    hour: "numeric", minute: "2-digit", timeZone: PLATFORM_TIME_ZONE, timeZoneName: "short",
  }).format(date);
}

export function statusTone(status: string | null | undefined): "is-success" | "is-info" | "is-warning" | "is-danger" | "is-neutral" {
  const value = (status || "").toLowerCase();
  if (value === "active") return "is-success";
  if (value === "trial") return "is-info";
  if (value === "suspended") return "is-danger";
  if (value === "expired" || value === "past_due") return "is-warning";
  return "is-neutral";
}

export const AUDIT_ACTION_LABELS: Record<string, string> = {
  TENANT_STATUS_CHANGED: "Store status changed",
  TENANT_TRIAL_EXTENDED: "Trial extended",
  TRIAL_TENANT_DELETED: "Trial store access removed",
  OWNER_RESET_ISSUED: "Owner password reset sent",
  OWNER_REINVITED: "Owner re-invited",
  OWNER_BOOTSTRAP_ISSUED: "Owner sign-in link issued",
  PEOPLE_PASSWORD_RESET_SENT: "Staff password reset sent",
  PEOPLE_SESSIONS_REVOKED: "Staff sessions revoked",
  PEOPLE_PASSWORD_CHANGE_REQUIRED: "Staff password change required",
  ODOO_PROVISION_RETRIED: "Store setup retried",
  ODOO_BINDING_CHANGED: "Store mapping changed",
};

export function humanizePlatformAction(action: string | null | undefined): string {
  if (!action) return "Platform action";
  return AUDIT_ACTION_LABELS[action] || action.replaceAll("_", " ").toLowerCase().replace(/^\w/, (letter) => letter.toUpperCase());
}

export function StatusBadge({ status }: { status: string | null | undefined }) {
  const value = status || "unknown";
  return (
    <span className={cn("pf-badge", statusTone(status))}>
      <span className="pf-badge-dot" aria-hidden="true" />
      {value}
    </span>
  );
}

export function PlatformPageHeader({
  title,
  description,
  actions,
  eyebrow,
}: {
  title: React.ReactNode;
  description?: React.ReactNode;
  actions?: React.ReactNode;
  eyebrow?: React.ReactNode;
}) {
  return (
    <header className="pf-page-head">
      <div style={{ minWidth: 0 }}>
        {eyebrow ? <p className="pf-small pf-muted" style={{ margin: "0 0 5px", fontWeight: 600 }}>{eyebrow}</p> : null}
        <h1 className="pf-title">{title}</h1>
        {description ? <p className="pf-subtitle">{description}</p> : null}
      </div>
      {actions ? <div className="pf-head-actions">{actions}</div> : null}
    </header>
  );
}

export function PlatformEmpty({
  title,
  description,
  action,
}: {
  title: string;
  description?: string;
  action?: React.ReactNode;
}) {
  return (
    <div className="pf-empty">
      <span className="pf-empty-icon" aria-hidden="true">
        <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7">
          <path d="M4 7h16M4 12h16M4 17h10" strokeLinecap="round" />
        </svg>
      </span>
      <p className="pf-empty-title">{title}</p>
      {description ? <p className="pf-empty-copy">{description}</p> : null}
      {action}
    </div>
  );
}

export function PlatformModal({
  open,
  title,
  description,
  onClose,
  children,
  footer,
  wide = false,
  busy = false,
}: {
  open: boolean;
  title: string;
  description?: React.ReactNode;
  onClose: () => void;
  children: React.ReactNode;
  footer?: React.ReactNode;
  wide?: boolean;
  busy?: boolean;
}) {
  const titleId = useId();
  const descriptionId = useId();
  const closeButton = useRef<HTMLButtonElement | null>(null);
  const closeRef = useRef(onClose);
  const busyRef = useRef(busy);

  useEffect(() => {
    closeRef.current = onClose;
    busyRef.current = busy;
  }, [onClose, busy]);

  useEffect(() => {
    if (!open) return;
    const previous = document.activeElement as HTMLElement | null;
    closeButton.current?.focus();
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape" && !busyRef.current) closeRef.current();
    };
    window.addEventListener("keydown", onKeyDown);
    return () => {
      window.removeEventListener("keydown", onKeyDown);
      previous?.focus?.();
    };
  }, [open]);

  if (!open) return null;

  return (
    <div
      className="pf-modal-backdrop"
      role="presentation"
      onMouseDown={(event) => {
        if (event.target === event.currentTarget && !busy) onClose();
      }}
    >
      <section
        className={cn("pf-modal", wide && "pf-modal-wide")}
        role="dialog"
        aria-modal="true"
        aria-labelledby={titleId}
        aria-describedby={description ? descriptionId : undefined}
      >
        <div className="pf-modal-head">
          <div>
            <h2 id={titleId} className="pf-modal-title">{title}</h2>
            {description ? <p id={descriptionId} className="pf-subtitle" style={{ marginTop: 6 }}>{description}</p> : null}
          </div>
          <button ref={closeButton} type="button" className="pf-icon-btn" onClick={onClose} disabled={busy} aria-label="Close dialog">
            <X size={16} aria-hidden="true" />
          </button>
        </div>
        <div className="pf-modal-body">{children}</div>
        {footer ? <div className="pf-modal-actions">{footer}</div> : null}
      </section>
    </div>
  );
}
