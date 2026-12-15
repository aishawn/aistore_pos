import json
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlsplit

import pytest

from connector_runner.adapters import GenericPortalAdapter, get_path
from connector_runner.errors import ConnectorError
from connector_runner.safety import UrlPolicy
from connector_runner.worker import RunnerSettings, Worker


LOGIN_PAGE = """<!doctype html>
<html><body>
<h1>Sign in</h1>
<form method="post" action="/login">
  <input type="hidden" name="csrf" value="xyz">
  <input name="user" autocomplete="username">
  <input type="password" name="pass" autocomplete="current-password">
  <button type="submit">Sign in</button>
</form>
</body></html>
"""

CAPTCHA_PAGE = """<!doctype html>
<html><body>
<h1>Verification required</h1>
<p>Please complete the captcha and enter the verification code we sent you.</p>
<form method="post" action="/captcha-login">
  <input name="user"><input type="password" name="pass"><button type="submit">Go</button>
</form>
</body></html>
"""

PRODUCTS_HTML = """<!doctype html>
<html><body>
<table><tbody>
  <tr><td>p1</td><td class="name">Alpha</td><td class="price">10.50</td></tr>
  <tr><td>p2</td><td class="name">Beta</td><td class="price">21.00</td></tr>
</tbody></table>
</body></html>
"""

BROKEN_HTML = """<!doctype html>
<html><body>
<table><tbody>
  <tr><td class="name">Alpha</td><td class="price">10.50</td></tr>
</tbody></table>
</body></html>
"""


class _Handler(BaseHTTPRequestHandler):
    def log_message(self, format, *args):
        return

    def _send(self, code, body=b"", content_type="text/html; charset=utf-8", headers=None):
        if isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        for name, value in (headers or {}).items():
            self.send_header(name, value)
        self.end_headers()
        if body:
            self.wfile.write(body)

    def _json(self, payload):
        self._send(200, json.dumps(payload), "application/json")

    def _authorized(self):
        return "session=ok" in (self.headers.get("Cookie") or "")

    def do_GET(self):
        parsed = urlsplit(self.path)
        path = parsed.path
        query = parse_qs(parsed.query)
        if path == "/login":
            self._send(200, LOGIN_PAGE)
            return
        if path == "/captcha-login":
            self._send(200, CAPTCHA_PAGE)
            return
        if not self._authorized():
            self._send(401, "login required")
            return
        if path == "/home":
            self._send(200, "<html><body><h1>Dashboard</h1></body></html>")
            return
        if path == "/products":
            page = int(query.get("page", ["1"])[0])
            pages = {
                1: {"data": {"items": [
                    {"id": "p1", "sku": "SKU1", "name": "Alpha", "price": "10.50", "taxRate": "0.10"},
                    {"id": "p2", "sku": "SKU2", "name": "Beta", "price": "21.00", "taxRate": "0.10"},
                ]}},
                2: {"data": {"items": [
                    {"id": "p3", "sku": "SKU3", "name": "Gamma", "price": "5.00", "taxRate": "0.10"},
                ]}},
            }
            self._json(pages.get(page, {"data": {"items": []}}))
            return
        if path == "/products-html":
            self._send(200, PRODUCTS_HTML)
            return
        if path == "/products-broken":
            self._send(200, BROKEN_HTML)
            return
        if path == "/inventory":
            self._json({"items": [
                {"productId": "p1", "outletId": "87", "quantity": 5, "updatedAt": "2026-01-01T00:00:00Z"},
            ]})
            return
        if path == "/sales":
            self._json({"data": {"items": [
                {
                    "id": "s1",
                    "createdAt": "2026-01-02T10:00:00Z",
                    "total": "21.00",
                    "tax": "1.91",
                    "currency": "AUD",
                    "lines": [
                        {"id": "L1", "productId": "p1", "name": "Alpha", "quantity": 2,
                         "unitPrice": "10.50", "lineTotal": "21.00", "tax": "1.91"},
                        {"productId": "p2", "name": "Beta", "quantity": 1, "unitPrice": "21.00"},
                    ],
                },
            ]}})
            return
        self._send(404, "not found")

    def do_POST(self):
        parsed = urlsplit(self.path)
        if parsed.path not in ("/login", "/captcha-login"):
            self._send(404, "not found")
            return
        length = int(self.headers.get("Content-Length") or 0)
        form = {k: v[0] for k, v in parse_qs(self.rfile.read(length).decode("utf-8")).items()}
        if parsed.path == "/captcha-login":
            self._send(200, CAPTCHA_PAGE)
            return
        if form.get("csrf") == "xyz" and form.get("user") == "alice" and form.get("pass") == "secret":
            self._send(303, b"", headers={"Location": "/home", "Set-Cookie": "session=ok; Path=/; HttpOnly"})
            return
        self._send(200, LOGIN_PAGE.replace("Sign in", "Invalid username or password"))


@pytest.fixture(scope="module")
def portal():
    server = ThreadingHTTPServer(("127.0.0.1", 0), _Handler)
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield f"http://127.0.0.1:{server.server_port}"
    finally:
        server.shutdown()
        server.server_close()


def _policy():
    return UrlPolicy(allow_private=True, allow_http=True)


def _adapter(base_url, datasets, password="secret", login_url="/login", success_check="Dashboard"):
    config = {
        "login": {
            "url": login_url,
            "usernameField": "user",
            "passwordField": "pass",
            "successCheck": success_check,
        },
        "datasets": datasets,
    }
    return GenericPortalAdapter(
        config=config,
        credentials={"username": "alice", "password": password},
        strategy="http-session",
        base_url=base_url,
        url_policy=_policy(),
        timeout=10.0,
    )


PRODUCT_FIELDS = {
    "externalId": "id",
    "sku": "sku",
    "name": "name",
    "price": "price",
    "taxRate": "taxRate",
}


def test_products_paginate_and_keep_external_id(portal):
    adapter = _adapter(portal, {
        "products": {
            "url": "/products",
            "format": "json",
            "rows": "data.items",
            "fields": PRODUCT_FIELDS,
            "pagination": {"mode": "page", "param": "page", "start": 1, "maxPages": 5},
        },
    })
    try:
        adapter.login()
        records = list(adapter.fetch_dataset("products"))
    finally:
        adapter.close()
    assert [item["externalId"] for item in records] == ["p1", "p2", "p3"]
    assert records[0]["name"] == "Alpha"
    assert records[0]["price"] == "10.50"
    assert adapter.dataset_complete["products"] is True


def test_pagination_stopped_at_max_pages_is_incomplete(portal):
    adapter = _adapter(portal, {
        "products": {
            "url": "/products",
            "format": "json",
            "rows": "data.items",
            "fields": PRODUCT_FIELDS,
            "pagination": {"mode": "page", "param": "page", "start": 1, "maxPages": 2},
        },
    })
    try:
        adapter.login()
        records = list(adapter.fetch_dataset("products"))
    finally:
        adapter.close()
    assert len(records) == 3
    assert adapter.dataset_complete["products"] is False


def test_inventory_and_sales_lines(portal):
    adapter = _adapter(portal, {
        "inventory": {
            "url": "/inventory",
            "format": "json",
            "rows": "items",
            "fields": {
                "externalId": "productId",
                "outletExternalId": "outletId",
                "quantity": "quantity",
                "observedAt": "updatedAt",
            },
        },
        "sales": {
            "url": "/sales",
            "format": "json",
            "rows": "data.items",
            "fields": {
                "externalId": "id",
                "occurredAt": "createdAt",
                "total": "total",
                "tax": "tax",
                "currency": "currency",
            },
            "lines": {
                "path": "lines",
                "fields": {
                    "lineKey": "id",
                    "externalProductId": "productId",
                    "name": "name",
                    "quantity": "quantity",
                    "unitPrice": "unitPrice",
                    "lineTotal": "lineTotal",
                    "tax": "tax",
                },
            },
        },
    })
    try:
        adapter.login()
        inventory = list(adapter.fetch_dataset("inventory"))
        sales = list(adapter.fetch_dataset("sales"))
    finally:
        adapter.close()
    assert inventory == [{
        "externalId": "p1",
        "outletExternalId": "87",
        "quantity": 5,
        "observedAt": "2026-01-01T00:00:00Z",
    }]
    assert len(sales) == 1
    assert sales[0]["externalId"] == "s1"
    assert sales[0]["lines"][0]["lineKey"] == "L1"
    assert sales[0]["lines"][1]["lineKey"] == "1"
    assert sales[0]["lines"][1]["externalProductId"] == "p2"


def test_html_table_rows(portal):
    adapter = _adapter(portal, {
        "products": {
            "url": "/products-html",
            "format": "html",
            "rows": "table tbody tr",
            "fields": {
                "externalId": 0,
                "name": "td.name",
                "price": {"selector": "td.price"},
            },
        },
    })
    try:
        adapter.login()
        records = list(adapter.fetch_dataset("products"))
    finally:
        adapter.close()
    assert [(item["externalId"], item["name"]) for item in records] == [
        ("p1", "Alpha"), ("p2", "Beta"),
    ]


def test_wrong_password_is_auth_failed(portal):
    adapter = _adapter(portal, {}, password="wrong")
    with pytest.raises(ConnectorError) as caught:
        adapter.login()
    adapter.close()
    assert caught.value.code == "AUTH_FAILED"
    assert caught.value.retryable is False


def test_captcha_is_action_required(portal):
    adapter = _adapter(portal, {}, login_url="/captcha-login")
    with pytest.raises(ConnectorError) as caught:
        adapter.login()
    adapter.close()
    assert caught.value.code == "ACTION_REQUIRED"


def test_rows_without_external_id_are_selector_changed(portal):
    adapter = _adapter(portal, {
        "products": {
            "url": "/products-broken",
            "format": "html",
            "rows": "table tbody tr",
            "fields": {"externalId": ".sku", "name": "td.name"},
        },
    })
    try:
        adapter.login()
        with pytest.raises(ConnectorError) as caught:
            list(adapter.fetch_dataset("products"))
    finally:
        adapter.close()
    assert caught.value.code == "SELECTOR_CHANGED"


def test_url_policy_blocks_private_networks_by_default():
    with pytest.raises(ConnectorError):
        UrlPolicy().validate("https://127.0.0.1/status")
    with pytest.raises(ConnectorError):
        UrlPolicy().validate("http://example.com/")
    assert UrlPolicy(allow_private=True, allow_http=True).validate("http://127.0.0.1:1234/login")


def test_get_path_handles_nested_and_indexed_values():
    payload = {"data": {"items": [{"id": 1}]}}
    assert get_path(payload, "data.items.0.id") == 1
    assert get_path(payload, "data.items[0].id") == 1
    missing = get_path(payload, "data.missing")
    assert missing is get_path(payload, "other.missing")
    assert missing is get_path(payload, "data.items.9.id")


class _FakeAdapter:
    def __init__(self, fail=None):
        self.fail = fail
        self.closed = False
        self.logged_in = False
        self.dataset_complete = {"products": True}

    def login(self):
        if self.fail:
            raise self.fail
        self.logged_in = True

    def fetch_dataset(self, dataset):
        if dataset == "products":
            yield {"externalId": "p1"}
            yield {"externalId": "p2"}
            yield {"externalId": "p3"}

    def close(self):
        self.closed = True


class _FakeClient:
    def __init__(self):
        self.batches = []
        self.finished = None

    def records(self, run_id, vendor_id, callback_token, dataset, records):
        self.batches.append((dataset, list(records)))

    def finish(self, run_id, vendor_id, callback_token, payload):
        self.finished = payload

    def heartbeat(self, run_id, vendor_id, callback_token):
        return None


def test_worker_posts_batches_and_finishes():
    client = _FakeClient()
    settings = RunnerSettings(pos_base_url="http://pos.invalid", runner_token="token", batch_size=2)
    worker = Worker(settings, client=client)
    adapter = _FakeAdapter()
    worker._build_adapter = lambda source, credentials: adapter
    worker.execute({
        "run": {"id": 1, "trigger": "MANUAL"},
        "vendorId": 7,
        "source": {"datasets": ["products"]},
        "credentials": {},
        "callbackToken": "run-token",
    })
    assert [len(batch) for _, batch in client.batches] == [2, 1]
    assert client.finished == {
        "status": "SUCCEEDED",
        "summary": {"products": {"records": 3, "complete": True}},
    }
    assert adapter.closed is True


def test_worker_reports_auth_failure_as_action_required():
    client = _FakeClient()
    settings = RunnerSettings(pos_base_url="http://pos.invalid", runner_token="token", batch_size=2)
    worker = Worker(settings, client=client)
    error = ConnectorError("AUTH_FAILED", "The source did not accept the username or password.")
    worker._build_adapter = lambda source, credentials: _FakeAdapter(fail=error)
    worker.execute({
        "run": {"id": 2, "trigger": "MANUAL"},
        "vendorId": 7,
        "source": {"datasets": ["products"]},
        "credentials": {},
        "callbackToken": "run-token",
    })
    assert client.finished["status"] == "ACTION_REQUIRED"
    assert client.finished["errorCode"] == "AUTH_FAILED"
    assert client.finished["retryable"] is False
