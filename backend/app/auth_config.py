"""Validate the public authentication origin before constructing the application."""

import os
import re
from dataclasses import dataclass
from ipaddress import IPv4Address


def _hostname(value: str) -> str:
    # Validate raw input before any URL parser can strip controls or split userinfo.
    if not value.isascii() or len(value) > 253:
        raise ValueError("Invalid authentication hostname")
    labels = value.lower().split(".")
    if not all(
        re.fullmatch(r"[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?", label)
        for label in labels
    ):
        raise ValueError("Invalid authentication hostname")
    # Reject ambiguous numeric hosts, including shortened and non-decimal IPv4.
    if re.fullmatch(r"[0-9]+|0x[0-9a-f]*", labels[-1]):
        try:
            return str(IPv4Address(value))
        except ValueError:
            raise ValueError("Invalid authentication hostname") from None
    return value.lower()


@dataclass(frozen=True)
class AuthConfig:
    base_url: str
    allowed_hosts: tuple[str, ...]

    @classmethod
    def from_env(cls) -> "AuthConfig":
        # This build has no real provider. Never fall back from another domain.
        if os.environ.get("AUTH_MODE", "mock") != "mock" or any(
            name in os.environ for name in ("STEAM_WEB_API_KEY", "STEAM_API_KEY")
        ):
            raise ValueError("This build requires isolated mock configuration")
        origin = os.environ.get("AUTH_BASE_URL")
        hosts = os.environ.get("ALLOWED_HOSTS")
        if not origin or not hosts:
            raise ValueError("AUTH_BASE_URL and ALLOWED_HOSTS are required")
        allowed = tuple(_hostname(host) for host in hosts.split(","))
        match = re.fullmatch(
            r"https://([a-z0-9.-]+)(?::([0-9]{1,5}))?/?", origin, re.ASCII | re.IGNORECASE
        )
        if not match:
            raise ValueError("AUTH_BASE_URL must be an absolute HTTPS origin")
        host, port = match.groups()
        host = _hostname(host)
        if port is not None and not 1 <= int(port) <= 65535:
            raise ValueError("Invalid AUTH_BASE_URL port")
        if host not in allowed:
            raise ValueError("AUTH_BASE_URL hostname is missing from ALLOWED_HOSTS")
        authority = host if port in (None, 443) else f"{host}:{port}"
        return cls(f"https://{authority}", allowed)
