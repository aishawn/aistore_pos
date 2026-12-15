"""URL and network policy for admin-supplied source addresses."""

from __future__ import annotations

import ipaddress
import socket
import time
from urllib.parse import urljoin, urlsplit

from .errors import ConnectorError


class UrlPolicy:
    """Only public hosts over https, plus explicitly allowed test settings.

    The allow_private / allow_http switches exist for local fixture tests and
    must never be enabled in a deployed runner.
    """

    def __init__(
        self,
        allow_private: bool = False,
        allow_http: bool = False,
        resolver=None,
        cache_seconds: float = 60.0,
    ):
        self.allow_private = allow_private
        self.allow_http = allow_http
        self._resolver = resolver or socket.getaddrinfo
        self._cache_seconds = cache_seconds
        self._cache: dict[tuple[str, int], float] = {}

    def resolve(self, base_url: str, reference: object, require_https: bool = True) -> str:
        if reference is None or str(reference).strip() == "":
            raise ConnectorError("INVALID_CONFIG", "A source page URL is required.")
        ref = str(reference).strip()
        url = urljoin(base_url, ref)
        return self.validate(url, require_https=require_https)

    def validate(self, url: str, require_https: bool = True) -> str:
        try:
            parts = urlsplit(url)
            scheme = (parts.scheme or "").lower()
            port = parts.port or (443 if scheme == "https" else 80)
        except ValueError as error:
            raise ConnectorError("INVALID_CONFIG", "A source URL is malformed.") from error
        if scheme not in ("http", "https"):
            raise ConnectorError("INVALID_CONFIG", "Only http(s) source URLs are allowed.")
        if require_https and scheme != "https" and not self.allow_http:
            raise ConnectorError("INVALID_CONFIG", "Only https source URLs are allowed.")
        if parts.username or parts.password:
            raise ConnectorError("INVALID_CONFIG", "Source URLs must not contain embedded credentials.")
        host = parts.hostname
        if not host:
            raise ConnectorError("INVALID_CONFIG", "A source URL needs a host.")
        self._assert_host_allowed(host, port)
        return url

    def _assert_host_allowed(self, host: str, port: int) -> None:
        if self.allow_private:
            return
        host = host.lower().rstrip(".")
        key = (host, port)
        now = time.monotonic()
        cached = self._cache.get(key)
        if cached is not None and cached > now:
            return
        try:
            infos = self._resolver(host, port, type=socket.SOCK_STREAM)
        except OSError as error:
            raise ConnectorError(
                "SOURCE_UNAVAILABLE",
                f"Could not resolve source host {host}.",
                retryable=True,
            ) from error
        if not infos:
            raise ConnectorError("SOURCE_UNAVAILABLE", f"Could not resolve source host {host}.", retryable=True)
        for info in infos:
            try:
                address = ipaddress.ip_address(info[4][0])
            except (ValueError, IndexError):
                continue
            if isinstance(address, ipaddress.IPv6Address) and address.ipv4_mapped:
                address = address.ipv4_mapped
            if not self._allowed(address):
                raise ConnectorError(
                    "INVALID_CONFIG",
                    "The source address resolves to a private or non-public network.",
                )
        self._cache[key] = now + self._cache_seconds

    @staticmethod
    def _allowed(address) -> bool:
        return bool(address.is_global) and not (
            address.is_private
            or address.is_loopback
            or address.is_link_local
            or address.is_multicast
            or address.is_reserved
            or address.is_unspecified
        )
