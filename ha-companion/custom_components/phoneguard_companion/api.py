"""Small async client for the Phone Guard companion Home Assistant API.

This module has no Home Assistant imports so it can be tested on its own.
"""

from __future__ import annotations

import asyncio
from dataclasses import dataclass
from typing import Any
from urllib.parse import quote, urlsplit

import aiohttp

API_PATH = "/api/ha/v1"
REQUEST_TIMEOUT = aiohttp.ClientTimeout(total=20)


class PhoneGuardError(Exception):
    """Base error for everything the client can raise."""


class InvalidAddressError(PhoneGuardError):
    """The companion address is not a valid HTTPS address."""


class CannotConnectError(PhoneGuardError):
    """The companion could not be reached (network, DNS, timeout)."""


class InvalidResponseError(PhoneGuardError):
    """The companion answered, but not with the expected JSON."""


class AuthError(PhoneGuardError):
    """HTTP 401: the access key is wrong or has been revoked."""


class ReadOnlyKeyError(PhoneGuardError):
    """HTTP 403: the access key is read-only and cannot change modes."""


class NotFoundError(PhoneGuardError):
    """HTTP 404: unknown phone or path."""


class RequestRejectedError(PhoneGuardError):
    """HTTP 400: the companion rejected the request."""


class RateLimitedError(PhoneGuardError):
    """HTTP 429: slow down. retry_after is the Retry-After value in seconds, if sent."""

    def __init__(self, message: str, retry_after: float | None) -> None:
        super().__init__(message)
        self.retry_after = retry_after


@dataclass(frozen=True, slots=True)
class Mode:
    id: str
    name: str


@dataclass(frozen=True, slots=True)
class Boost:
    mode: str
    until: int


@dataclass(frozen=True, slots=True)
class Location:
    lat: float
    lon: float
    accuracy: int | None
    at: int


@dataclass(frozen=True, slots=True)
class Tracking:
    state: str  # "waiting", "tracking" or "stopping"
    until: int | None


@dataclass(frozen=True, slots=True)
class Phone:
    id: str
    name: str
    model: str
    app: str | None
    last_seen: int | None
    battery: int | None
    mode: str
    mode_name: str
    modes: tuple[Mode, ...]
    override: str | None
    boost: Boost | None
    location: Location | None
    tracking: Tracking | None = None  # None when idle, or when the companion is too old to say
    # Everything below is None when an older companion does not send it.
    charging: bool | None = None
    plug: str | None = None  # "ac", "usb", "wireless" or "" (not plugged in)
    network: str | None = None  # "wifi", "mobile" or "none"
    next_alarm: int | None = None  # ms since epoch
    ringer: str | None = None  # "normal", "vibrate" or "silent"
    screen_time_today_min: int | None = None
    security_patch: str | None = None  # "YYYY-MM-DD"
    system_update_available: bool | None = None
    app_update_available: bool | None = None


@dataclass(frozen=True, slots=True)
class State:
    version: int
    companion: str
    phones: tuple[Phone, ...]


def normalise_address(address: str, *, allow_insecure: bool = False) -> str:
    """Return the companion base address, or raise InvalidAddressError.

    Only HTTPS is accepted. ``allow_insecure`` exists so the test suite can talk
    to a plain-HTTP local server; the integration never sets it.
    """
    message = "Enter the HTTPS address of your companion, for example https://name.workers.dev"
    parts = urlsplit(address.strip())
    allowed_schemes = {"https", "http"} if allow_insecure else {"https"}
    if parts.scheme not in allowed_schemes or not parts.hostname:
        raise InvalidAddressError(message)
    if parts.query or parts.fragment or parts.username or parts.password:
        raise InvalidAddressError(message)
    try:
        parts.port  # raises ValueError for a malformed port
    except ValueError as err:
        raise InvalidAddressError(message) from err
    return f"{parts.scheme}://{parts.netloc}{parts.path.rstrip('/')}"


def unique_id_for_address(address: str) -> str:
    """Return the key used to detect a companion that is already set up.

    Host names are case-insensitive and :443 is the default for https, so
    ``https://Name.workers.dev:443`` and ``https://name.workers.dev`` are one companion.
    """
    base = normalise_address(address)
    parts = urlsplit(base)
    port = parts.port
    host = parts.hostname or ""
    if port is not None and port != 443:
        host = f"{host}:{port}"
    return f"{parts.scheme}://{host}{parts.path}"


def _opt_int(value: Any) -> int | None:
    return None if value is None else int(value)


def _opt_str(value: Any) -> str | None:
    return None if value is None else str(value)


def _opt_bool(value: Any) -> bool | None:
    """Only a real JSON boolean counts; anything else is treated as unknown."""
    return value if isinstance(value, bool) else None


def _parse_phone(data: dict[str, Any]) -> Phone:
    boost = data.get("boost")
    location = data.get("location")
    return Phone(
        id=str(data["id"]),
        name=str(data["name"]),
        model=str(data["model"]),
        app=_opt_str(data.get("app")),
        last_seen=_opt_int(data.get("last_seen")),
        battery=_opt_int(data.get("battery")),
        mode=str(data["mode"]),
        mode_name=str(data["mode_name"]),
        modes=tuple(Mode(id=str(m["id"]), name=str(m["name"])) for m in data["modes"]),
        override=_opt_str(data.get("override")),
        boost=None
        if boost is None
        else Boost(mode=str(boost["mode"]), until=int(boost["until"])),
        location=None
        if location is None
        else Location(
            lat=float(location["lat"]),
            lon=float(location["lon"]),
            accuracy=_opt_int(location.get("accuracy")),
            at=int(location["at"]),
        ),
        tracking=_parse_tracking(data.get("tracking")),
        charging=_opt_bool(data.get("charging")),
        plug=_opt_str(data.get("plug")),
        network=_opt_str(data.get("network")),
        next_alarm=_opt_int(data.get("next_alarm")),
        ringer=_opt_str(data.get("ringer")),
        screen_time_today_min=_opt_int(data.get("screen_time_today_min")),
        security_patch=_opt_str(data.get("security_patch")),
        system_update_available=_opt_bool(data.get("system_update_available")),
        app_update_available=_opt_bool(data.get("app_update_available")),
    )


def _parse_tracking(data: Any) -> Tracking | None:
    """Companions older than 0.21.0 omit the key entirely; null means not tracking."""
    if data is None:
        return None
    return Tracking(state=str(data["state"]), until=_opt_int(data.get("until")))


def parse_state(data: Any) -> State:
    """Turn the JSON from GET /state into typed objects."""
    try:
        return State(
            version=int(data["version"]),
            companion=str(data["companion"]),
            phones=tuple(_parse_phone(phone) for phone in data["phones"]),
        )
    except (KeyError, TypeError, ValueError) as err:
        raise InvalidResponseError("Unexpected response from the companion") from err


def _retry_after(value: str | None) -> float | None:
    if value is None:
        return None
    try:
        return max(0.0, float(value))
    except ValueError:
        return None


class PhoneGuardClient:
    """Talks to one companion with one access key."""

    def __init__(
        self,
        session: aiohttp.ClientSession,
        address: str,
        access_key: str,
        *,
        allow_insecure: bool = False,
    ) -> None:
        self._session = session
        self._base = normalise_address(address, allow_insecure=allow_insecure)
        self._headers = {
            "Authorization": f"Bearer {access_key}",
            "Accept": "application/json",
        }

    @property
    def base_url(self) -> str:
        return self._base

    async def get_state(self) -> State:
        """Return every phone the companion knows about."""
        return parse_state(await self._request("GET", "/state"))

    async def set_mode(self, phone_id: str, mode: str | None) -> None:
        """Override a phone's mode. ``None`` means follow the timetable again."""
        path = f"/phones/{quote(phone_id, safe='')}/mode"
        body = await self._request("POST", path, {"mode": mode})
        if body.get("ok") is not True:
            raise InvalidResponseError("Companion did not confirm the mode change")

    async def set_tracking(self, phone_id: str, minutes: int) -> None:
        """Start tracking a phone for ``minutes`` (1-60), or stop with 0."""
        path = f"/phones/{quote(phone_id, safe='')}/track"
        body = await self._request("POST", path, {"minutes": minutes})
        if body.get("ok") is not True:
            raise InvalidResponseError("Companion did not confirm the tracking change")

    async def ring(self, phone_id: str) -> None:
        """Make the phone ring, even on silent."""
        path = f"/phones/{quote(phone_id, safe='')}/ring"
        body = await self._request("POST", path, {})
        if body.get("ok") is not True:
            raise InvalidResponseError("Companion did not confirm the ring")

    async def send_message(self, phone_id: str, message: str, title: str | None = None) -> None:
        """Show a message on the phone. ``title`` becomes the sender line."""
        path = f"/phones/{quote(phone_id, safe='')}/message"
        payload: dict[str, Any] = {"message": message}
        if title is not None:
            payload["title"] = title
        body = await self._request("POST", path, payload)
        if body.get("ok") is not True:
            raise InvalidResponseError("Companion did not confirm the message")

    async def _request(
        self, method: str, path: str, json_body: dict[str, Any] | None = None
    ) -> dict[str, Any]:
        url = f"{self._base}{API_PATH}{path}"
        try:
            async with self._session.request(
                method,
                url,
                headers=self._headers,
                json=json_body,
                timeout=REQUEST_TIMEOUT,
            ) as response:
                status = response.status
                retry_after = _retry_after(response.headers.get("Retry-After"))
                try:
                    payload: Any = await response.json(content_type=None)
                except ValueError:
                    payload = None
        except (aiohttp.ClientError, asyncio.TimeoutError) as err:
            raise CannotConnectError("Could not reach the companion") from err

        message = None
        if isinstance(payload, dict) and isinstance(payload.get("error"), str):
            message = payload["error"]

        if status == 401:
            raise AuthError(message or "The access key was rejected")
        if status == 403:
            raise ReadOnlyKeyError(message or "This access key is read-only")
        if status == 404:
            raise NotFoundError(message or "Not found")
        if status == 400:
            raise RequestRejectedError(message or "The companion rejected the request")
        if status == 429:
            raise RateLimitedError(message or "Rate limited", retry_after)
        if status >= 400:
            raise PhoneGuardError(message or f"Unexpected HTTP {status}")
        if not isinstance(payload, dict):
            raise InvalidResponseError("Unexpected response from the companion")
        return payload
