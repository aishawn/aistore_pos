import assert from "node:assert/strict";
import { test } from "node:test";
import { buildShopfrontOverview } from "./shopfront-overview.ts";

const NOW = "2026-12-19T00:00:00.000Z";

function schedule(storeSchedules: Record<string, unknown> = {}) {
  return {
    timezone: "Australia/Melbourne",
    sync_scheduler_enabled: true,
    daily_times: ["02:30", "08:30"],
    full_inventory_times: ["02:30", "08:30"],
    interval_minutes: 30,
    store_schedules: storeSchedules,
    jobs: [
      { id: "shopfront-sync-interval", next_run_time: "2026-12-19T00:14:00+08:00" },
      { id: "shopfront-sync-interval-sca", next_run_time: "2026-12-19T00:44:00+08:00" },
      { id: "shopfront-sync-0230", next_run_time: "2026-12-19T23:30:00+08:00" },
      { id: "shopfront-sync-0830", next_run_time: "2026-12-19T05:30:00+08:00" },
    ],
  };
}

function scaStore() {
  return [{
    store_key: "sca",
    vendor: "sca",
    timezone: "Australia/Melbourne",
    auth_mode: "web_session",
    token_status: "not_applicable",
    web_session: {
      configured: true,
      enabled: true,
      status: "active",
      last_login_at: "2026-12-18T15:30:01.736454Z",
      last_login_error: null,
      session: { authenticated: false },
    },
  }];
}

function skrStores() {
  return [{
    store_key: "skr",
    vendor: "skr",
    timezone: "Australia/Melbourne",
    auth_mode: "oauth",
    token_status: "active",
    token_scopes: [],
  }];
}

function summary(terminalId: number, freshness: string, successId: number | null) {
  return {
    freshness,
    latest_terminal: {
      id: terminalId,
      status: freshness === "fresh" ? "completed" : "partial",
      phase: freshness === "fresh" ? "completed" : "completed_with_warnings",
      started_at: "2026-12-18T15:39:00Z",
      finished_at: "2026-12-18T15:40:00Z",
    },
    latest_success: successId === null ? null : {
      id: successId,
      status: "completed",
      finished_at: "2026-12-18T15:20:00Z",
    },
  };
}

function scaStatus() {
  return {
    runtime: { runtime_sha: "f084d50b9875eaf97f33ce9d26bd0a400382cb8a" },
    sync_health: {
      sca: {
        by_type: {
          daily_sync: summary(5011, "fresh", 5011),
          customers: summary(5012, "partial", null),
          settings_import: summary(5007, "partial", null),
          extended_data: summary(5013, "partial", null),
          supply_chain: summary(4937, "fresh", 4937),
        },
      },
    },
    data: [
      {
        id: 5011,
        type: "daily_sync",
        status: "completed",
        payload: {
          sale_total: 120,
          sales_offset: 120,
          sales_import_audit: {
            primary: { expected: 120, imported: 120, skipped: 0, rejected: 0, unmatched_lines: 0 },
          },
        },
      },
      {
        id: 5012,
        type: "customers",
        status: "partial",
        payload: {
          customers: 78,
          pos_staged_by_store: {
            sca: { customers: 78, imported: 77, skipped: 1, errors: 1 },
          },
          native_customer_import_warnings: "sensitive customer details",
        },
      },
      {
        id: 5007,
        type: "settings_import",
        status: "partial",
        payload: {
          staged: {
            counts: {
              tax_rates: 3,
              payment_methods: 6,
              registers: 1,
              promotions: 126,
              closures: 1000,
            },
            errors: {
              price_sets: "Shopfront GraphQL returned errors ... 402",
            },
            unavailable: {
              users: "not exposed",
              receipts: "not exposed",
            },
          },
          promote: {
            store_key: "sca",
            counts: {
              tax_rates_updated: 1,
              payment_methods_updated: 0,
              tax_rates_skipped_invalid_amount: 0,
              tax_rates_skipped_missing_amount: 0,
            },
          },
        },
      },
      {
        id: 5013,
        type: "extended_data",
        status: "partial",
        payload: {
          counts: {
            customer_payments: 16,
            promotions: 126,
          },
          errors: {
            price_sets: "402",
            customer_payments: "1 source payment record rejected by POS",
          },
          unavailable: { users: "not exposed" },
          native_customer_payments_by_store: { sca: 15 },
        },
      },
      {
        id: 4937,
        type: "supply_chain",
        status: "completed",
        payload: {
          suppliers: 111,
          purchase_orders: 2469,
          errors: [],
          pos_native_by_store: {
            sca: { suppliers: 111, purchase_orders: 2469 },
          },
        },
      },
    ],
  };
}

test("SCA overview shows connection, schedule, per-area counts and only safe warnings", () => {
  const overview = buildShopfrontOverview({
    generatedAt: NOW,
    sourceKey: "sca",
    targetKey: "sca",
    schedule: schedule({
      sca: {
        daily_times: ["02:30"],
        full_inventory_times: ["02:30"],
        interval_minutes: 60,
      },
    }),
    stores: scaStore(),
    status: scaStatus(),
  });

  assert.equal(overview.connection.state, "connected");
  assert.equal(overview.connection.authMode, "web_session");
  assert.equal(overview.schedule?.intervalMinutes, 60);
  assert.deepEqual(overview.schedule?.dailyTimes, ["02:30"]);
  assert.equal(overview.schedule?.nextRunAt, "2026-12-19T00:44:00+08:00");
  assert.equal(overview.sync.state, "warnings");
  assert.equal(overview.runtimeSha, "f084d50b9875eaf97f33ce9d26bd0a400382cb8a");

  const byKey = new Map(overview.sync.areas.map((area) => [area.key, area]));
  assert.equal(byKey.get("sales")?.state, "up-to-date");
  assert.equal(byKey.get("customers")?.state, "warnings");
  assert.equal(byKey.get("settings")?.state, "warnings");
  assert.equal(byKey.get("extras")?.state, "warnings");
  assert.equal(byKey.get("supply")?.state, "up-to-date");

  assert.equal(
    byKey.get("sales")?.metrics.find((metric) => metric.label === "Imported")?.value,
    "120 of 120 sales",
  );
  assert.equal(
    byKey.get("customers")?.metrics.find((metric) => metric.label === "Imported")?.value,
    "77 of 78 customers",
  );
  assert.equal(
    byKey.get("settings")?.metrics.find((metric) => metric.label === "Shopfront source")?.value,
    "3 tax rates · 6 payment methods · 1 register",
  );
  assert.equal(
    byKey.get("settings")?.metrics.find((metric) => metric.label === "Shopfront source")?.hint,
    "1 tax rate updated in the latest sync",
  );
  assert.equal(
    byKey.get("extras")?.metrics.find((metric) => metric.label === "Imported")?.value,
    "15 of 16 customer payments",
  );
  assert.equal(
    byKey.get("supply")?.metrics.find((metric) => metric.label === "Imported")?.value,
    "111 suppliers · 2,469 purchase orders",
  );

  const warningCodes = overview.sync.warnings.map((warning) => warning.code);
  assert.equal(warningCodes.includes("customers-rejected"), true);
  assert.equal(warningCodes.includes("shopfront-price-sets"), true);
  assert.equal(warningCodes.includes("customer-payments-rejected"), true);
  assert.equal(warningCodes.includes("shopfront-read-limits"), true);
  assert.equal(new Set(warningCodes).size, warningCodes.length);
  assert.equal(JSON.stringify(overview).includes("sensitive customer details"), false);
  assert.equal(JSON.stringify(overview).includes("Shopfront GraphQL"), false);
  assert.equal(JSON.stringify(overview).includes("402"), false);
});

test("SKR multi-target data is selected for the requesting POS store", () => {
  const status = {
    sync_health: {
      skr: {
        by_type: {
          daily_sync: summary(5001, "fresh", 5001),
          customers: summary(5002, "fresh", 5002),
          settings_import: summary(4975, "fresh", 4975),
          extended_data: summary(5003, "fresh", 5003),
          supply_chain: summary(4992, "fresh", 4992),
        },
      },
    },
    data: [
      {
        id: 5001,
        type: "daily_sync",
        status: "completed",
        payload: {
          sale_total: 203,
          sales_import_audit: {
            primary: { expected: 203, imported: 203, skipped: 0, rejected: 0, unmatched_lines: 0 },
            "primary:demo": { expected: 190, imported: 190, skipped: 0, rejected: 0, unmatched_lines: 0 },
          },
        },
      },
      {
        id: 5002,
        type: "customers",
        status: "completed",
        payload: {
          customers: 21,
          pos_staged_by_store: {
            skr: { customers: 21, imported: 21, skipped: 0, errors: 0 },
            demo: { customers: 21, imported: 21, skipped: 0, errors: 0 },
          },
        },
      },
      {
        id: 4975,
        type: "settings_import",
        status: "completed",
        payload: {
          staged: {
            counts: { tax_rates: 17, payment_methods: 4, registers: 2 },
            errors: {},
            unavailable: {},
          },
          promote: {
            by_store: {
              skr: { counts: { tax_rates_updated: 1, payment_methods_updated: 0 } },
              demo: { counts: { tax_rates_updated: 1, payment_methods_updated: 0 } },
            },
          },
        },
      },
      {
        id: 5003,
        type: "extended_data",
        status: "completed",
        payload: {
          counts: { promotions: 643, customer_payments: 2 },
          errors: {},
          unavailable: {},
          native_customer_payments_by_store: { skr: 2, demo: 2 },
        },
      },
      {
        id: 4992,
        type: "supply_chain",
        status: "completed",
        payload: {
          suppliers: 111,
          purchase_orders: 2469,
          errors: [],
          pos_native_by_store: {
            skr: { suppliers: 111, purchase_orders: 2469 },
            demo: { suppliers: 111, purchase_orders: 2469 },
          },
        },
      },
    ],
  };

  const overview = buildShopfrontOverview({
    generatedAt: NOW,
    sourceKey: "skr",
    targetKey: "demo",
    schedule: schedule(),
    stores: skrStores(),
    status,
  });

  assert.equal(overview.connection.state, "connected");
  assert.equal(overview.connection.authMode, "oauth");
  assert.equal(overview.schedule?.intervalMinutes, 30);
  assert.deepEqual(overview.schedule?.dailyTimes, ["02:30", "08:30"]);
  const sales = overview.sync.areas.find((area) => area.key === "sales");
  const customers = overview.sync.areas.find((area) => area.key === "customers");
  assert.equal(sales?.metrics.find((metric) => metric.label === "Imported")?.value, "190 of 190 sales");
  assert.equal(customers?.metrics.find((metric) => metric.label === "Imported")?.value, "21 of 21 customers");
  assert.equal(overview.sync.state, "up-to-date");
});

test("missing job payload never invents a zero count", () => {
  const overview = buildShopfrontOverview({
    generatedAt: NOW,
    sourceKey: "sca",
    targetKey: "sca",
    schedule: schedule({
      sca: { daily_times: ["02:30"], full_inventory_times: ["02:30"], interval_minutes: 60 },
    }),
    stores: scaStore(),
    status: {
      sync_health: {
        sca: {
          by_type: {
            customers: summary(7777, "partial", null),
          },
        },
      },
      data: [],
    },
  });

  const customers = overview.sync.areas.find((area) => area.key === "customers");
  assert.equal(customers?.metrics.length, 0);
  assert.equal(
    overview.sync.warnings.some((warning) => warning.code === "customers-sync-warnings"),
    true,
  );
});

test("connection states distinguish untested, expired OAuth and unmapped sources", () => {
  const untested = buildShopfrontOverview({
    generatedAt: NOW,
    sourceKey: "sca",
    targetKey: "sca",
    schedule: schedule(),
    stores: [{
      store_key: "sca",
      auth_mode: "web_session",
      web_session: { configured: true, last_login_at: null, last_login_error: null },
    }],
    status: null,
  });
  assert.equal(untested.connection.state, "untested");
  assert.equal(untested.connection.canEditCredentials, true);

  const expired = buildShopfrontOverview({
    generatedAt: NOW,
    sourceKey: "skr",
    targetKey: "skr",
    schedule: schedule(),
    stores: [{
      store_key: "skr",
      auth_mode: "oauth",
      token_status: "expired",
    }],
    status: null,
  });
  assert.equal(expired.connection.state, "authorization-needed");
  assert.equal(expired.connection.canEditCredentials, false);

  const unmapped = buildShopfrontOverview({
    generatedAt: NOW,
    sourceKey: null,
    targetKey: "sca",
    schedule: schedule(),
    stores: null,
    status: null,
  });
  assert.equal(unmapped.connection.state, "not-mapped");
  assert.equal(unmapped.connection.canTest, false);
  assert.equal(unmapped.sync.areas.length, 0);
});

test("a disabled scheduler has no next run", () => {
  const payload = { ...schedule(), sync_scheduler_enabled: false };
  const overview = buildShopfrontOverview({
    generatedAt: NOW,
    sourceKey: "sca",
    targetKey: "sca",
    schedule: payload,
    stores: scaStore(),
    status: scaStatus(),
  });
  assert.equal(overview.schedule?.schedulerEnabled, false);
  assert.equal(overview.schedule?.nextRunAt, null);
});
