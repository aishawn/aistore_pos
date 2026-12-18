import Link from "next/link";
import { ArrowUpRight, BookOpen, Code2, ShieldCheck } from "lucide-react";

const contractLinkClass =
  "inline-flex min-h-10 items-center gap-2 rounded border border-[var(--oh-border)] bg-[var(--oh-surface)] px-3 text-sm font-semibold text-[var(--oh-text)] no-underline hover:border-[var(--oh-primary)] hover:text-[var(--oh-primary)]";

const apiModules = [
  {
    name: "Auth & account",
    description: "Sign-in, token refresh, account-to-store access, users, and roles.",
  },
  {
    name: "Catalog & inventory",
    description: "Products, classifications, supplier product offers, inventory levels, adjustments, and inventory history.",
  },
  {
    name: "Pricing & promotions",
    description: "Price lists, tax rates, promotions, competitor prices, and bulk or future price changes.",
  },
  {
    name: "Sales & checkout",
    description: "Sell screen, checkout quotes, sales history, refunds, and receipt expiry review.",
  },
  {
    name: "Registers & payments",
    description: "Register sessions, closures, payment methods, EFTPOS connectors, and sale keys.",
  },
  {
    name: "Customers & gift cards",
    description: "Customers, groups, account payments, statements, and gift cards.",
  },
  {
    name: "Purchasing & suppliers",
    description: "Suppliers, purchase orders, receiving, order reviews, and supply-chain planning.",
  },
  {
    name: "Reports & analytics",
    description: "Store sales, purchasing, and profit reports.",
  },
  {
    name: "AI & insights",
    description: "Assistant, forecasts, replenishment, invoice capture, retail shadow, and wine guidance.",
  },
  {
    name: "Integrations & sync",
    description: "Shopfront sync, data-source connectors, host and vendor connections, sync health, and webhooks.",
  },
  {
    name: "Settings & configuration",
    description: "Store, company, receipt and label templates, displays, notifications, and devices.",
  },
  {
    name: "Platform & public",
    description: "Store provisioning, platform operations and audit, public sign-up, and runtime version.",
  },
];

const quickStartExample = `# 1. Exchange a dedicated store user's credentials for a token
curl -s -X POST "https://<store-host>/api/auth/login" \\
  -H "Content-Type: application/json" \\
  -d '{"username":"api-user","password":"<password>"}'

# 2. Call the API with data.accessToken from the response
curl -s "https://<store-host>/api/products?page=1&size=20" \\
  -H "Authorization: Bearer <accessToken>"`;

export default function ApiDocsPage() {
  return (
    <main className="mx-auto w-full max-w-5xl px-4 py-8 text-[var(--oh-text)] sm:px-6 lg:px-8">
      <header className="border-b border-[var(--oh-border)] pb-6">
        <div className="flex items-center gap-2 text-sm font-medium text-[var(--oh-primary)]">
          <BookOpen size={16} aria-hidden="true" /> Developer resources
        </div>
        <h1 className="mt-2 text-2xl font-semibold">Orithos API documentation</h1>
        <p className="mt-2 max-w-3xl text-sm leading-6 text-[var(--oh-muted)]">
          Reference for the internal API behind the signed-in Orithos POS store application, plus the supported
          integration entry points. The OpenAPI document is generated from the running backend and describes the
          active store API operations and schemas.
        </p>
      </header>

      <section className="grid gap-6 border-b border-[var(--oh-border)] py-6 md:grid-cols-2" aria-label="API references">
        <article className="flex flex-col items-start gap-3">
          <div className="flex items-center gap-2 font-semibold"><Code2 size={18} className="text-[var(--oh-primary)]" aria-hidden="true" /> Internal POS API</div>
          <p className="text-sm leading-6 text-[var(--oh-muted)]">
            Used by the signed-in Orithos application and controlled services. It uses the store session or a
            Bearer access token and the Orithos response envelope; it is not a partner integration credential.
          </p>
          <a className={contractLinkClass} href="/openapi.json" target="_blank" rel="noreferrer">
            Internal OpenAPI JSON <ArrowUpRight size={15} aria-hidden="true" />
          </a>
        </article>

        <article className="flex flex-col items-start gap-3 border-t border-[var(--oh-border)] pt-5 md:border-l md:border-t-0 md:pl-6 md:pt-0">
          <div className="flex items-center gap-2 font-semibold"><ShieldCheck size={18} className="text-[var(--oh-primary)]" aria-hidden="true" /> Partner integrations</div>
          <p className="text-sm leading-6 text-[var(--oh-muted)]">
            Partner integrations are provisioned separately from the POS application API. Contact Orithos to
            confirm availability and receive the current contract, scopes, and onboarding details.
          </p>
          <Link href="https://orithos.com.au/help?topic=integrations" target="_blank" rel="noreferrer" className={contractLinkClass}>
            Partner integration support <ArrowUpRight size={15} aria-hidden="true" />
          </Link>
        </article>
      </section>

      <section className="border-b border-[var(--oh-border)] py-6" aria-labelledby="api-conventions">
        <h2 id="api-conventions" className="text-lg font-semibold">How the internal API works</h2>
        <dl className="mt-4 grid gap-5 md:grid-cols-2">
          <div>
            <dt className="text-sm font-semibold">Authentication</dt>
            <dd className="mt-1 text-sm leading-6 text-[var(--oh-muted)]">
              The web application calls the backend through the same-origin Next.js BFF, which attaches the
              store session cookie. Direct API clients obtain an access token from{" "}
              <code className="text-[var(--oh-text)]">POST /api/auth/login</code> and send{" "}
              <code className="text-[var(--oh-text)]">Authorization: Bearer &lt;accessToken&gt;</code>.
              Public routes and service-token integration callbacks use their own rules.
              Store administrators can create a dedicated user and view the same steps under{" "}
              <Link href="/settings/account?tab=developer" className="font-semibold text-[var(--oh-primary)] underline">
                Settings → Account → Developer &amp; API
              </Link>.
            </dd>
          </div>
          <div>
            <dt className="text-sm font-semibold">Scope and permissions</dt>
            <dd className="mt-1 text-sm leading-6 text-[var(--oh-muted)]">
              Store operations derive the vendor and outlet scope from the authenticated user. Role permissions
              still apply; a valid token does not grant access to another store&apos;s data.
            </dd>
          </div>
          <div>
            <dt className="text-sm font-semibold">Response envelope</dt>
            <dd className="mt-1 text-sm leading-6 text-[var(--oh-muted)]">
              JSON responses use{" "}
              <code className="text-[var(--oh-text)]">{"{ code, message, data }"}</code>. A{" "}
              <code className="text-[var(--oh-text)]">code</code> of 0 means success. Business failures can return
              HTTP 200 with a non-zero <code className="text-[var(--oh-text)]">code</code>, so callers must check
              both the HTTP status and the envelope code. Paged results use{" "}
              <code className="text-[var(--oh-text)]">{"{ items, total, page, size }"}</code>.
            </dd>
          </div>
          <div>
            <dt className="text-sm font-semibold">Base URL and active routes</dt>
            <dd className="mt-1 text-sm leading-6 text-[var(--oh-muted)]">
              Use the current Orithos store host as the base URL; the OpenAPI document uses the relative server
              URL <code className="text-[var(--oh-text)]">/</code>. Classic routes outside the native Orithos
              ledger return HTTP 410 and are omitted from the document.
            </dd>
          </div>
        </dl>
        <div className="mt-5 rounded-md border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
          <div className="text-sm font-semibold">Quick start</div>
          <pre className="mt-2 overflow-x-auto text-xs leading-5 text-[var(--oh-text)]">
            <code>{quickStartExample}</code>
          </pre>
          <p className="mt-3 text-sm leading-6 text-[var(--oh-muted)]">
            Access tokens expire. Refresh them with{" "}
            <code className="text-[var(--oh-text)]">POST /api/auth/refresh</code> using the returned{" "}
            <code className="text-[var(--oh-text)]">data.refreshToken</code>, and store the new refresh token.
            Long-lived API keys are not issued in this release.
          </p>
        </div>
      </section>

      <section className="border-b border-[var(--oh-border)] py-6" aria-labelledby="api-modules">
        <h2 id="api-modules" className="text-lg font-semibold">API modules</h2>
        <p className="mt-2 max-w-3xl text-sm leading-6 text-[var(--oh-muted)]">
          The OpenAPI document groups operations under these module tags. Follow a tag in the JSON document to
          see its operations, parameters, request bodies, and response schemas.
        </p>
        <ul className="mt-4 grid gap-4 md:grid-cols-2">
          {apiModules.map((module) => (
            <li key={module.name} className="rounded border border-[var(--oh-border)] bg-[var(--oh-surface)] p-4">
              <div className="text-sm font-semibold">{module.name}</div>
              <p className="mt-1 text-sm leading-6 text-[var(--oh-muted)]">{module.description}</p>
            </li>
          ))}
        </ul>
      </section>

      <section className="max-w-3xl border-b border-[var(--oh-border)] py-6">
        <h2 className="text-lg font-semibold">Legacy API</h2>
        <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">
          The legacy <code className="text-[var(--oh-text)]">/api/pos/v1/*</code> API is retired and returns HTTP 410. Do not use legacy API tokens or endpoints; request the current approved integration contract through Help &amp; Support.
        </p>
        <p className="mt-2 text-sm leading-6 text-[var(--oh-muted)]">
          Classic POS routes outside the native Orithos ledger also return HTTP 410 and are omitted from the
          OpenAPI document. Current examples include stocktake and stock-list, webhooks, gift cards, promotions,
          notifications and ticket templates, some customer and supply-chain operations, and some report routes.
          These are unavailable through the API until a native replacement is released.
        </p>
      </section>

      <footer className="flex flex-wrap items-center gap-x-5 gap-y-2 pt-5 text-sm">
        <Link href="https://orithos.com.au/help?topic=integrations" target="_blank" rel="noreferrer" className="font-semibold text-[var(--oh-primary)] hover:underline">
          Help &amp; Support
        </Link>
        <span className="text-[var(--oh-muted)]">Partner access and production availability are subject to Orithos approval.</span>
      </footer>
    </main>
  );
}
