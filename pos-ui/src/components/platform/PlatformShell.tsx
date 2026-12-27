"use client";

import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import {
  Activity,
  AlertTriangle,
  BarChart3,
  LayoutDashboard,
  LogOut,
  Menu,
  ScrollText,
  Settings,
  Store,
  Users,
  X,
  type LucideIcon,
} from "lucide-react";
import { OrithosLogo } from "@/components/OrithosLogo";
import { useAuth } from "@/lib/auth";
import { cn } from "@/lib/utils";
import { tenantBaseDomain } from "@/lib/tenant-host";

type NavItem = {
  href: string;
  label: string;
  icon: LucideIcon;
  permission?: string;
  match?: (pathname: string) => boolean;
};

type NavGroup = { label: string; items: NavItem[] };

function exactOrChild(href: string) {
  return (pathname: string) => pathname === href || pathname.startsWith(`${href}/`);
}

const NAV_GROUPS: NavGroup[] = [
  {
    label: "Daily",
    items: [
      {
        href: "/platform/overview",
        label: "Overview",
        icon: LayoutDashboard,
        permission: "platform.store.read",
        match: (pathname) => pathname === "/platform" || pathname === "/platform/overview",
      },
      {
        href: "/platform/stores",
        label: "Stores",
        icon: Store,
        permission: "platform.store.read",
        match: exactOrChild("/platform/stores"),
      },
      {
        href: "/platform/people",
        label: "People & access",
        icon: Users,
        permission: "platform.user.read",
        match: exactOrChild("/platform/people"),
      },
    ],
  },
  {
    label: "Insight",
    items: [
      {
        href: "/platform/usage",
        label: "Usage",
        icon: BarChart3,
        permission: "platform.usage.read",
        match: exactOrChild("/platform/usage"),
      },
    ],
  },
  {
    label: "Reliability",
    items: [
      {
        href: "/platform/operations",
        label: "Operations",
        icon: Activity,
        permission: "platform.operations.read",
        match: exactOrChild("/platform/operations"),
      },
      {
        href: "/platform/failures",
        label: "Failures",
        icon: AlertTriangle,
        permission: "platform.operations.read",
        match: exactOrChild("/platform/failures"),
      },
    ],
  },
  {
    label: "Governance",
    items: [
      {
        href: "/platform/audit",
        label: "Audit log",
        icon: ScrollText,
        permission: "platform.audit.read",
        match: exactOrChild("/platform/audit"),
      },
    ],
  },
  {
    label: "Configuration",
    items: [
      {
        href: "/platform/settings",
        label: "Settings",
        icon: Settings,
        match: (pathname) =>
          exactOrChild("/platform/settings")(pathname)
          || pathname.startsWith("/platform/demo-reset")
          || pathname.startsWith("/platform/pricing/competitor-sources"),
      },
    ],
  },
];

const PAGE_LABELS: Record<string, string> = {
  "/platform/overview": "Overview",
  "/platform/stores": "Stores",
  "/platform/people": "People & access",
  "/platform/usage": "Usage",
  "/platform/operations": "Operations",
  "/platform/failures": "Failures",
  "/platform/audit": "Audit log",
  "/platform/settings": "Settings",
  "/platform/demo-reset": "Demo sandbox",
  "/platform/pricing/competitor-sources": "Competitor sources",
};

function currentLabel(pathname: string): string {
  if (pathname.startsWith("/platform/stores/")) return "Store detail";
  const exact = PAGE_LABELS[pathname];
  if (exact) return exact;
  const matched = Object.keys(PAGE_LABELS)
    .filter((href) => pathname.startsWith(`${href}/`))
    .sort((left, right) => right.length - left.length)[0];
  return matched ? PAGE_LABELS[matched] : "Platform";
}

function roleLabel(role: string | null | undefined): string {
  if (!role) return "Operator";
  return role.charAt(0) + role.slice(1).toLowerCase();
}

/**
 * Control-plane chrome for app.*. This is intentionally separate from the store POS
 * shell so platform density, navigation and hierarchy can evolve independently.
 */
export function PlatformShell({ children }: { children: React.ReactNode }) {
  const pathname = usePathname();
  const { user, ready, logout } = useAuth();
  const [navOpen, setNavOpen] = useState(false);

  useEffect(() => {
    setNavOpen(false);
  }, [pathname]);

  useEffect(() => {
    if (!navOpen) return;
    const previous = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === "Escape") setNavOpen(false);
    };
    window.addEventListener("keydown", onKeyDown);
    return () => {
      document.body.style.overflow = previous;
      window.removeEventListener("keydown", onKeyDown);
    };
  }, [navOpen]);

  async function onLogout() {
    await logout();
    window.location.replace("/login");
  }

  if (!ready) {
    return (
      <div className="pf-app" aria-busy="true">
        <div className="grid min-h-dvh w-full place-items-center text-sm" style={{ color: "var(--pf-muted)" }}>
          Loading platform console…
        </div>
      </div>
    );
  }

  if (!user) {
    return (
      <main className="mx-auto flex min-h-dvh max-w-lg flex-col justify-center gap-4 px-4 py-10">
        <OrithosLogo />
        <section role="alert" className="space-y-3">
          <h1 className="text-xl font-semibold">Your session could not be loaded</h1>
          <p className="text-sm text-[var(--oh-text-secondary)]">Try again, or sign in to open the platform console.</p>
        </section>
        <div className="flex flex-wrap items-center gap-3">
          <button type="button" className="pf-btn pf-btn-secondary" onClick={() => window.location.reload()}>Retry</button>
          <Link href="/login" className="pf-btn pf-btn-ghost">Sign in</Link>
        </div>
      </main>
    );
  }

  if (!user.platformOperator) {
    return (
      <main className="mx-auto flex min-h-dvh max-w-lg flex-col justify-center gap-4 px-4 py-10">
        <OrithosLogo />
        <h1 className="text-xl font-semibold">Platform operator access required</h1>
        <p className="text-sm text-[var(--oh-text-secondary)]">
          This console lists every store. Your account needs an explicit platform role; store administration alone does not grant access.
        </p>
        <Link href="/login" className="text-sm font-semibold text-[var(--oh-primary)] hover:underline">Back to sign in</Link>
      </main>
    );
  }

  const permissions = new Set(user.platformPermissions ?? []);
  const visibleGroups = NAV_GROUPS
    .map((group) => ({
      ...group,
      items: group.items.filter((item) => !item.permission || permissions.has(item.permission)),
    }))
    .filter((group) => group.items.length > 0);
  const label = currentLabel(pathname);
  const initial = (user.name || user.username || "O").trim().slice(0, 1).toUpperCase();
  const isStoreDetail = pathname.startsWith("/platform/stores/");
  const controlPlaneHost = `app.${tenantBaseDomain()}`;

  return (
    <div className="pf-app">
      <a href="#pf-main" className="pf-skip">Skip to content</a>
      {navOpen ? <div className="pf-nav-scrim" aria-hidden="true" onClick={() => setNavOpen(false)} /> : null}
      <aside id="pf-navigation" className={cn("pf-sidebar", navOpen && "is-open")} aria-label="Platform navigation">
        <Link href="/platform/overview" className="pf-brand" aria-label="Orithos platform overview">
          <OrithosLogo inverse />
        </Link>
        <div className="pf-brand-copy" style={{ margin: "-13px 8px 18px" }}>
          <small>Platform console</small>
        </div>
        <button
          type="button"
          className="pf-icon-btn pf-sidebar-close"
          aria-label="Close navigation"
          onClick={() => setNavOpen(false)}
          style={{ position: "absolute", right: 10, top: 16, borderColor: "var(--pf-rail-line)", background: "transparent", color: "#fff" }}
        >
          <X size={17} aria-hidden="true" />
        </button>
        <nav className="pf-nav" aria-label="Platform sections">
          {visibleGroups.map((group) => (
            <div className="pf-nav-group" key={group.label}>
              <p className="pf-nav-label">{group.label}</p>
              {group.items.map((item) => {
                const active = item.match ? item.match(pathname) : pathname === item.href;
                const Icon = item.icon;
                return (
                  <Link
                    key={item.href}
                    href={item.href}
                    className={cn("pf-nav-link", active && "is-active")}
                    aria-current={active ? "page" : undefined}
                  >
                    <Icon className="pf-nav-icon" size={17} strokeWidth={1.8} aria-hidden="true" />
                    {item.label}
                  </Link>
                );
              })}
            </div>
          ))}
        </nav>
        <div className="pf-sidebar-foot">
          <div className="pf-user">
            <span className="pf-avatar" aria-hidden="true">{initial}</span>
            <div className="pf-user-copy">
              <div className="pf-user-name">{user.name || user.username}</div>
              <div className="pf-user-role">{roleLabel(user.platformRole)}</div>
              <div className="pf-user-email" title={user.email || undefined}>{user.email || "Platform access"}</div>
            </div>
          </div>
          <button type="button" onClick={() => void onLogout()} className="pf-btn pf-signout">
            <LogOut size={14} aria-hidden="true" /> Sign out
          </button>
        </div>
      </aside>

      <div className="pf-main">
        <header className="pf-topbar">
          <div className="pf-inline" style={{ minWidth: 0 }}>
            <button
              type="button"
              className="pf-menu-btn"
              aria-label="Open navigation"
              aria-controls="pf-navigation"
              aria-expanded={navOpen}
              onClick={() => setNavOpen(true)}
            >
              <Menu size={18} aria-hidden="true" />
            </button>
            <div className="pf-crumbs" aria-label="Breadcrumb">
              <span>Platform</span>
              <span className="pf-crumb-sep" aria-hidden="true">/</span>
              {isStoreDetail ? (
                <>
                  <Link href="/platform/stores">Stores</Link>
                  <span className="pf-crumb-sep" aria-hidden="true">/</span>
                  <strong aria-current="page">Store detail</strong>
                </>
              ) : (
                <strong aria-current="page">{label}</strong>
              )}
            </div>
          </div>
          <div className="pf-topbar-right">
            <span className="pf-topbar-name">Signed in as {user.name || user.username}</span>
            <span className="pf-env-badge" title={`Control plane host: ${controlPlaneHost}`}>
              <span className="pf-env-dot" aria-hidden="true" />
              Control plane
            </span>
          </div>
        </header>
        <main id="pf-main" className="pf-content" tabIndex={-1}>{children}</main>
      </div>
    </div>
  );
}
