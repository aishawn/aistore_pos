"""Built-in adapter implementations. Each adapter version matches a manifest shipped by the POS."""

from __future__ import annotations

import json
import re
import time
from typing import Any, Iterator
from urllib.parse import parse_qsl, urlencode, urlsplit, urlunsplit

import httpx
from bs4 import BeautifulSoup, Tag

from .errors import ConnectorError
from .safety import UrlPolicy

_MISSING = object()
_CHALLENGE_MARKERS = (
    "captcha",
    "recaptcha",
    "hcaptcha",
    "verify you are human",
    "two-factor",
    "two factor",
    "verification code",
    "security code",
    "multi-factor",
)
_USER_AGENT = "OrithosConnector/1.0 (read-only store data sync)"


def get_path(value: Any, path: Any) -> Any:
    """Resolve a dotted / indexed path; returns the _MISSING sentinel when absent."""
    if path is None:
        return value
    text = str(path).strip()
    if text == "":
        return value
    current = value
    for part in re.split(r"\.|\[|\]", text):
        part = part.strip()
        if part == "":
            continue
        if isinstance(current, dict):
            if part not in current:
                return _MISSING
            current = current[part]
        elif isinstance(current, list):
            if not part.isdigit():
                return _MISSING
            index = int(part)
            if index >= len(current):
                return _MISSING
            current = current[index]
        else:
            return _MISSING
    return current


def _with_page(url: str, param: str, value: int) -> str:
    parts = urlsplit(url)
    query = dict(parse_qsl(parts.query, keep_blank_values=True))
    query[param] = str(value)
    return urlunsplit((parts.scheme, parts.netloc, parts.path, urlencode(query), ""))


def _is_challenge(text: str) -> bool:
    lowered = (text or "").lower()
    return any(marker in lowered for marker in _CHALLENGE_MARKERS)


class GenericPortalAdapter:
    """Username/password portal adapter: HTTP session or headless browser."""

    def __init__(
        self,
        config: dict,
        credentials: dict,
        strategy: str,
        base_url: str,
        url_policy: UrlPolicy,
        timeout: float = 30.0,
    ):
        if strategy not in ("http-session", "browser-session"):
            raise ConnectorError("INVALID_CONFIG", "Unsupported connection method.")
        if not isinstance(config, dict):
            raise ConnectorError("INVALID_CONFIG", "The source settings are invalid.")
        self.config = config
        self.credentials = credentials if isinstance(credentials, dict) else {}
        self.strategy = strategy
        self.base_url = base_url
        self.policy = url_policy
        self.timeout = float(timeout)
        self._http: httpx.Client | None = None
        self._pw = None
        self._browser = None
        self._context = None
        self._page = None
        self._logged_in = False
        # Set after a dataset generator finishes. True means the adapter saw
        # an explicit end (single configured page or an empty next page), not
        # merely that it stopped at maxPages.
        self.dataset_complete: dict[str, bool] = {}

    # --------------------------------------------------------------- lifecycle

    def close(self) -> None:
        try:
            if self._context is not None:
                self._context.close()
        except Exception:
            pass
        try:
            if self._browser is not None:
                self._browser.close()
        except Exception:
            pass
        try:
            if self._pw is not None:
                self._pw.stop()
        except Exception:
            pass
        try:
            if self._http is not None:
                self._http.close()
        except Exception:
            pass

    def login(self) -> None:
        login_cfg = self.config.get("login")
        if not isinstance(login_cfg, dict):
            raise ConnectorError("INVALID_CONFIG", "Login settings are required.")
        login_url = self.policy.resolve(self.base_url, login_cfg.get("url"), True)
        username = self.credentials.get("username")
        password = self.credentials.get("password")
        if not username or not password:
            raise ConnectorError("CREDENTIAL_MISSING", "Username and password are required.")
        if self.strategy == "http-session":
            self._login_http(login_url, login_cfg, str(username), str(password))
        else:
            self._login_browser(login_url, login_cfg, str(username), str(password))
        self._logged_in = True

    # -------------------------------------------------------------- http session

    def _ensure_http(self) -> None:
        if self._http is None:
            self._http = httpx.Client(
                timeout=httpx.Timeout(self.timeout),
                headers={"User-Agent": _USER_AGENT},
                follow_redirects=False,
            )

    def _request(self, method: str, url: str, data: dict | None = None, max_redirects: int = 5):
        self._ensure_http()
        method = method.upper()
        current = self.policy.validate(url, require_https=True)
        body = data
        for _ in range(max_redirects + 1):
            try:
                if method == "POST":
                    response = self._http.post(current, data=body, follow_redirects=False)
                else:
                    response = self._http.get(current, follow_redirects=False)
            except httpx.TimeoutException as error:
                raise ConnectorError("SOURCE_UNAVAILABLE", "The source timed out.", retryable=True) from error
            except httpx.HTTPError as error:
                raise ConnectorError("SOURCE_UNAVAILABLE", "The source could not be reached.", retryable=True) from error
            self._check_response(response)
            if response.status_code in (301, 302, 303, 307, 308):
                location = response.headers.get("location")
                if not location:
                    raise ConnectorError("SOURCE_UNAVAILABLE", "The source returned an invalid redirect.", retryable=True)
                current = self.policy.resolve(str(response.url), location, True)
                if response.status_code in (301, 302, 303):
                    method = "GET"
                    body = None
                continue
            return response
        raise ConnectorError("SOURCE_UNAVAILABLE", "The source redirected too many times.", retryable=True)

    @staticmethod
    def _check_response(response) -> None:
        code = response.status_code
        if code in (401, 403):
            raise ConnectorError("AUTH_FAILED", "The source rejected the login or denied access.")
        if code == 429:
            raise ConnectorError("RATE_LIMITED", "The source is rate limiting requests.", retryable=True)
        if code >= 500:
            raise ConnectorError("SOURCE_UNAVAILABLE", f"The source returned HTTP {code}.", retryable=True)
        if code >= 400:
            raise ConnectorError("INVALID_CONFIG", f"The source returned HTTP {code} for a configured page.")

    def _login_http(self, login_url: str, cfg: dict, username: str, password: str) -> None:
        username_field = cfg.get("usernameField")
        password_field = cfg.get("passwordField")
        if not username_field or not password_field:
            raise ConnectorError("INVALID_CONFIG", "Login form field names are required.")
        page = self._request("GET", login_url)
        soup = BeautifulSoup(page.text, "html.parser")
        password_input = soup.find("input", attrs={"name": str(password_field)})
        form = password_input.find_parent("form") if isinstance(password_input, Tag) else None
        target = login_url
        data: dict[str, str] = {}
        if form is not None:
            action = form.get("action")
            if action:
                target = self.policy.resolve(login_url, action, True)
            for hidden in form.select('input[type="hidden"]'):
                name = hidden.get("name")
                if name:
                    data[str(name)] = str(hidden.get("value") or "")
        data[str(username_field)] = username
        data[str(password_field)] = password
        response = self._request("POST", target, data=data)
        self._assert_login_success(str(response.url), response.text, cfg.get("successCheck"))

    def _assert_login_success(self, url: str, text: str, success_check: Any) -> None:
        check = None if success_check is None else str(success_check).strip()
        if check:
            if check in url or check in (text or ""):
                return
        else:
            lowered = (text or "").lower()
            if 'type="password"' not in lowered and "type='password'" not in lowered:
                return
        if _is_challenge(url + " " + (text or "")):
            raise ConnectorError(
                "ACTION_REQUIRED",
                "The source requires a verification step (CAPTCHA or multi-factor login).",
            )
        raise ConnectorError("AUTH_FAILED", "The source did not accept the username or password.")

    # ----------------------------------------------------------- browser session

    def _login_browser(self, login_url: str, cfg: dict, username: str, password: str) -> None:
        from playwright.sync_api import Error as PlaywrightError
        from playwright.sync_api import sync_playwright

        username_selector = cfg.get("usernameSelector")
        password_selector = cfg.get("passwordSelector")
        submit_selector = cfg.get("submitSelector")
        if not username_selector or not password_selector or not submit_selector:
            raise ConnectorError("INVALID_CONFIG", "Login selectors are required for the browser method.")
        try:
            self._pw = sync_playwright().start()
            self._browser = self._pw.chromium.launch(
                headless=True, args=["--no-sandbox", "--disable-dev-shm-usage"]
            )
            self._context = self._browser.new_context(user_agent=_USER_AGENT)
            self._context.route("**/*", self._guard_route)
            self._page = self._context.new_page()
            self._goto(login_url)
        except ConnectorError:
            raise
        except PlaywrightError as error:
            raise ConnectorError("SOURCE_UNAVAILABLE", "The browser could not open the source.", retryable=True) from error
        try:
            self._page.fill(str(username_selector), username, timeout=self.timeout * 1000)
            self._page.fill(str(password_selector), password, timeout=self.timeout * 1000)
            self._page.click(str(submit_selector), timeout=self.timeout * 1000)
        except PlaywrightError as error:
            raise ConnectorError("SELECTOR_CHANGED", "The login form fields were not found.") from error
        self._wait_for_login(cfg)

    def _guard_route(self, route) -> None:
        url = route.request.url
        try:
            scheme = urlsplit(url).scheme.lower()
            if scheme in ("data", "blob", "about"):
                route.continue_()
                return
            if scheme not in ("http", "https"):
                route.abort()
                return
            self.policy.validate(url, require_https=False)
            route.continue_()
        except Exception:
            route.abort()

    def _goto(self, url: str):
        from playwright.sync_api import Error as PlaywrightError

        url = self.policy.resolve(self.base_url, url, True)
        try:
            response = self._page.goto(url, wait_until="domcontentloaded", timeout=self.timeout * 1000)
        except PlaywrightError as error:
            raise ConnectorError("SOURCE_UNAVAILABLE", "The source page did not load.", retryable=True) from error
        if response is not None:
            code = response.status
            if code in (401, 403):
                raise ConnectorError("AUTH_FAILED", "The source rejected the login or denied access.")
            if code == 429:
                raise ConnectorError("RATE_LIMITED", "The source is rate limiting requests.", retryable=True)
            if code >= 500:
                raise ConnectorError("SOURCE_UNAVAILABLE", f"The source returned HTTP {code}.", retryable=True)
            if code >= 400:
                raise ConnectorError("INVALID_CONFIG", f"The source returned HTTP {code} for a configured page.")
        return response

    def _wait_for_login(self, cfg: dict) -> None:
        success_url = cfg.get("successUrlContains")
        success_url = None if success_url is None else str(success_url).strip()
        password_selector = cfg.get("passwordSelector")
        deadline = time.monotonic() + min(self.timeout, 30.0)
        while time.monotonic() < deadline:
            try:
                self._page.wait_for_load_state("domcontentloaded", timeout=2000)
            except Exception:
                pass
            if success_url:
                if success_url in self._page.url:
                    return
            else:
                try:
                    if self._page.locator(str(password_selector)).count() == 0:
                        return
                except Exception:
                    pass
            try:
                self._page.wait_for_timeout(400)
            except Exception:
                break
        try:
            content = self._page.content()
        except Exception:
            content = ""
        if _is_challenge(self._page.url + " " + content):
            raise ConnectorError(
                "ACTION_REQUIRED",
                "The source requires a verification step (CAPTCHA or multi-factor login).",
            )
        raise ConnectorError("AUTH_FAILED", "The source did not accept the username or password.")

    # ------------------------------------------------------------------- fetch

    def fetch_dataset(self, dataset: str) -> Iterator[dict]:
        if not self._logged_in:
            raise ConnectorError("INVALID_CONFIG", "Login has not completed.")
        dataset = str(dataset or "").strip().lower()
        cfg = self._dataset_config(dataset)
        fmt = str(cfg.get("format") or "json").lower()
        if fmt not in ("json", "html"):
            raise ConnectorError("INVALID_CONFIG", "Dataset format must be json or html.")
        fields = cfg.get("fields")
        if not isinstance(fields, dict) or not fields:
            raise ConnectorError("INVALID_CONFIG", "A field mapping is required for each selected dataset.")
        if dataset == "sales" and cfg.get("lines") is not None and fmt != "json":
            raise ConnectorError("INVALID_CONFIG", "Sale line extraction requires JSON format.")
        self.dataset_complete[dataset] = False
        if self.strategy == "http-session":
            yield from self._fetch_http(dataset, cfg, fmt, fields)
        else:
            yield from self._fetch_browser(dataset, cfg, fmt, fields)

    def _dataset_config(self, dataset: str) -> dict:
        datasets = self.config.get("datasets")
        if not isinstance(datasets, dict) or not isinstance(datasets.get(dataset), dict):
            raise ConnectorError("INVALID_CONFIG", f"Dataset '{dataset}' is not configured.")
        return datasets[dataset]

    def _page_urls(self, cfg: dict) -> Iterator[str]:
        url = self.policy.resolve(self.base_url, cfg.get("url"), True)
        pagination = cfg.get("pagination")
        if not isinstance(pagination, dict):
            yield url
            return
        mode = str(pagination.get("mode") or "none").lower()
        if mode in ("", "none"):
            yield url
            return
        if mode != "page":
            raise ConnectorError("INVALID_CONFIG", "Only page-number pagination is supported.")
        param = str(pagination.get("param") or "page")
        try:
            start = int(pagination.get("start") or 1)
            max_pages = int(pagination.get("maxPages") or 1)
        except (TypeError, ValueError) as error:
            raise ConnectorError("INVALID_CONFIG", "Pagination start and maxPages must be integers.") from error
        max_pages = max(1, min(max_pages, 1000))
        for page in range(start, start + max_pages):
            yield _with_page(url, param, page)

    def _rows_json(self, payload: Any, rows_path: Any) -> list:
        rows = get_path(payload, rows_path)
        if rows is _MISSING:
            raise ConnectorError("SELECTOR_CHANGED", "The configured rows path was not found in the response.")
        if not isinstance(rows, list):
            raise ConnectorError("SELECTOR_CHANGED", "The configured rows path is not a list.")
        return rows

    def _rows_html(self, html: str, selector: Any) -> list[Tag]:
        if not selector:
            raise ConnectorError("INVALID_CONFIG", "An HTML row selector is required.")
        soup = BeautifulSoup(html, "html.parser")
        try:
            return soup.select(str(selector))
        except Exception as error:
            raise ConnectorError("INVALID_CONFIG", "The HTML row selector is invalid.") from error

    def _fetch_http(self, dataset: str, cfg: dict, fmt: str, fields: dict) -> Iterator[dict]:
        pagination = cfg.get("pagination")
        page_mode = isinstance(pagination, dict) and str(pagination.get("mode") or "none").lower() == "page"
        for page_index, page_url in enumerate(self._page_urls(cfg)):
            response = self._request("GET", page_url)
            if fmt == "json":
                try:
                    payload = response.json()
                except Exception as error:
                    raise ConnectorError("SELECTOR_CHANGED", "The source response is not valid JSON.") from error
                rows = self._rows_json(payload, cfg.get("rows"))
                records = self._records_from_rows(rows, fmt, fields, dataset, cfg)
            else:
                rows = self._rows_html(response.text, cfg.get("rows"))
                records = self._records_from_rows(rows, fmt, fields, dataset, cfg)
            count = 0
            for record in records:
                count += 1
                yield record
            if page_index > 0 and count == 0:
                self.dataset_complete[dataset] = True
                return
            if not page_mode:
                self.dataset_complete[dataset] = True
                return
            if count == 0:
                self.dataset_complete[dataset] = True
                return
        self.dataset_complete[dataset] = False

    def _fetch_browser(self, dataset: str, cfg: dict, fmt: str, fields: dict) -> Iterator[dict]:
        pagination = cfg.get("pagination")
        page_mode = isinstance(pagination, dict) and str(pagination.get("mode") or "none").lower() == "page"
        for page_index, page_url in enumerate(self._page_urls(cfg)):
            self._goto(page_url)
            if fmt == "json":
                try:
                    text = self._page.evaluate("document.body ? document.body.innerText : ''") or ""
                    payload = json.loads(text)
                except ConnectorError:
                    raise
                except Exception as error:
                    raise ConnectorError("SELECTOR_CHANGED", "The source response is not valid JSON.") from error
                rows = self._rows_json(payload, cfg.get("rows"))
            else:
                rows = self._rows_html(self._page.content(), cfg.get("rows"))
            records = self._records_from_rows(rows, fmt, fields, dataset, cfg)
            count = 0
            for record in records:
                count += 1
                yield record
            if not page_mode:
                self.dataset_complete[dataset] = True
                return
            if count == 0:
                self.dataset_complete[dataset] = True
                return
        self.dataset_complete[dataset] = False

    def _records_from_rows(
        self,
        rows: list,
        fmt: str,
        fields: dict,
        dataset: str,
        cfg: dict,
    ) -> Iterator[dict]:
        seen = 0
        valid = 0
        for row in rows:
            seen += 1
            if fmt == "json":
                if not isinstance(row, dict):
                    raise ConnectorError("SELECTOR_CHANGED", "A source row was not a JSON object.")
                record = self._record_json(row, fields)
            else:
                if not isinstance(row, Tag):
                    continue
                record = self._record_html(row, fields)
            external_id = record.get("externalId")
            if external_id is None or str(external_id).strip() == "":
                continue
            record["externalId"] = str(external_id).strip()
            if dataset == "sales" and isinstance(cfg.get("lines"), dict) and fmt == "json":
                record["lines"] = self._sale_lines(row, cfg["lines"])
            valid += 1
            yield record
        if seen > 0 and valid == 0:
            raise ConnectorError(
                "SELECTOR_CHANGED",
                "Rows were found but none had an externalId. Update the field mapping.",
            )

    @staticmethod
    def _record_json(row: dict, fields: dict) -> dict:
        record: dict[str, Any] = {}
        for key, spec in fields.items():
            value = get_path(row, spec)
            if value is _MISSING or value is None:
                continue
            if isinstance(value, (dict, list)):
                raise ConnectorError("SELECTOR_CHANGED", f"Field '{key}' is not a scalar value.")
            record[str(key)] = value
        return record

    @staticmethod
    def _record_html(row: Tag, fields: dict) -> dict:
        record: dict[str, Any] = {}
        cells = None
        for key, spec in fields.items():
            value = None
            if isinstance(spec, bool):
                raise ConnectorError("INVALID_CONFIG", f"HTML field '{key}' must be a selector or column index.")
            if isinstance(spec, int):
                if cells is None:
                    cells = row.find_all(["td", "th"])
                if 0 <= spec < len(cells):
                    value = cells[spec].get_text(" ", strip=True)
            elif isinstance(spec, str):
                element = row.select_one(spec)
                if element is not None:
                    value = element.get_text(" ", strip=True)
            elif isinstance(spec, dict):
                selector = spec.get("selector")
                element = row.select_one(str(selector)) if selector else row
                if element is not None:
                    attribute = spec.get("attribute")
                    if attribute:
                        value = element.get(str(attribute))
                    else:
                        value = element.get_text(" ", strip=True)
            else:
                raise ConnectorError("INVALID_CONFIG", f"HTML field '{key}' has an unsupported mapping.")
            if value is not None and str(value).strip() != "":
                record[str(key)] = str(value)
        return record

    def _sale_lines(self, row: dict, lines_cfg: dict) -> list[dict]:
        fields = lines_cfg.get("fields")
        if not isinstance(fields, dict) or not fields:
            raise ConnectorError("INVALID_CONFIG", "Sale line field mapping is required.")
        path = lines_cfg.get("path")
        raw_lines = get_path(row, path)
        if raw_lines is _MISSING:
            raise ConnectorError("SELECTOR_CHANGED", "The configured sale lines path was not found.")
        if raw_lines is None:
            raw_lines = []
        if not isinstance(raw_lines, list):
            raise ConnectorError("SELECTOR_CHANGED", "The configured sale lines path is not a list.")
        lines: list[dict] = []
        for index, raw in enumerate(raw_lines):
            if not isinstance(raw, dict):
                raise ConnectorError("SELECTOR_CHANGED", "A sale line was not a JSON object.")
            record = self._record_json(raw, fields)
            key = record.get("lineKey")
            record["lineKey"] = str(key).strip() if key is not None and str(key).strip() else str(index)
            lines.append(record)
        return lines
