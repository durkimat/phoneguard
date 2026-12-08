"""Tests for the pure API client. These need aiohttp and pytest, not Home Assistant.

api.py is loaded by file path: importing the package would run its __init__.py,
which imports Home Assistant.
"""

from __future__ import annotations

import asyncio
import copy
import importlib.util
import socket
import sys
from pathlib import Path
from typing import Any

import aiohttp
import pytest
from aiohttp import web
from aiohttp.test_utils import TestServer

API_FILE = (
    Path(__file__).resolve().parent.parent
    / "custom_components"
    / "phoneguard_companion"
    / "api.py"
)
_spec = importlib.util.spec_from_file_location("pg_companion_api", API_FILE)
api = importlib.util.module_from_spec(_spec)
sys.modules["pg_companion_api"] = api
_spec.loader.exec_module(api)

# These tests talk to a local aiohttp server. The Home Assistant harness blocks sockets
# by default, so allow them for this module.
pytestmark = pytest.mark.enable_socket

KEY = "pgk_test_key"

SAMPLE_STATE = {
    "version": 1,
    "companion": "0.20.0",
    "phones": [
        {
            "id": "phone-a",
            "name": "Alex's phone",
            "model": "Pixel 8",
            "app": "1.2.3",
            "last_seen": 1_765_000_000_000,
            "battery": 71,
            "mode": "school",
            "mode_name": "School",
            "modes": [{"id": "school", "name": "School"}, {"id": "home", "name": "Home"}],
            "override": "home",
            "boost": {"mode": "home", "until": 1_765_000_600_000},
            "location": {"lat": 51.5, "lon": -0.12, "accuracy": 12, "at": 1_765_000_000_000},
        },
        {
            "id": "phone b/odd",
            "name": "Sam",
            "model": "Phone X",
            "app": None,
            "last_seen": None,
            "battery": None,
            "mode": "home",
            "mode_name": "Home",
            "modes": [{"id": "home", "name": "Home"}],
            "override": None,
            "boost": None,
            "location": None,
        },
    ],
}


def run(coro: Any) -> Any:
    try:
        return asyncio.run(coro)
    finally:
        # asyncio.run() leaves no current event loop behind. The Home Assistant pytest
        # plugin (used by test_integration.py in the same session) needs one.
        asyncio.set_event_loop(asyncio.new_event_loop())


def make_app(seen: list[dict[str, Any]], status_for: dict[str, int] | None = None) -> web.Application:
    """A tiny stand-in companion. ``status_for`` maps a path suffix to a forced error status."""
    forced = status_for or {}

    async def state(request: web.Request) -> web.Response:
        seen.append({"method": "GET", "path": request.path, "auth": request.headers.get("Authorization")})
        if "state" in forced:
            return _error(forced["state"], request)
        return web.json_response(SAMPLE_STATE)

    async def mode(request: web.Request) -> web.Response:
        body = await request.json()
        seen.append({"method": "POST", "path": request.raw_path, "auth": request.headers.get("Authorization"), "body": body})
        if "mode" in forced:
            return _error(forced["mode"], request)
        return web.json_response({"ok": True})

    def action(name: str):
        async def handler(request: web.Request) -> web.Response:
            body = await request.json()
            seen.append({"method": "POST", "path": request.raw_path, "auth": request.headers.get("Authorization"), "body": body})
            if name in forced:
                return _error(forced[name], request)
            return web.json_response({"ok": True})

        return handler

    app = web.Application()
    app.router.add_get("/api/ha/v1/state", state)
    app.router.add_post("/api/ha/v1/phones/{id}/mode", mode)
    app.router.add_post("/api/ha/v1/phones/{id}/track", action("track"))
    app.router.add_post("/api/ha/v1/phones/{id}/ring", action("ring"))
    app.router.add_post("/api/ha/v1/phones/{id}/message", action("message"))
    return app


def _error(status: int, request: web.Request) -> web.Response:
    headers = {"Retry-After": "42"} if status == 429 else {}
    return web.json_response({"error": f"boom {status}"}, status=status, headers=headers)


async def with_server(app: web.Application, scenario):
    async with TestServer(app) as server:
        base = str(server.make_url("")).rstrip("/")
        async with aiohttp.ClientSession() as session:
            return await scenario(session, base)


# --- address handling -----------------------------------------------------

@pytest.mark.parametrize(
    "value, expected",
    [
        ("https://name.workers.dev", "https://name.workers.dev"),
        ("  https://name.workers.dev/  ", "https://name.workers.dev"),
        ("https://Name.workers.dev:8443/sub/", "https://Name.workers.dev:8443/sub"),
    ],
)
def test_normalise_accepts_https(value: str, expected: str) -> None:
    assert api.normalise_address(value) == expected


@pytest.mark.parametrize(
    "value",
    [
        "http://name.workers.dev",
        "name.workers.dev",
        "ftp://name.workers.dev",
        "https://",
        "https://name.workers.dev/?x=1",
        "https://name.workers.dev/#frag",
        "https://user:pass@name.workers.dev",
        "https://name.workers.dev:99999x",
        "",
    ],
)
def test_normalise_rejects_everything_but_https(value: str) -> None:
    with pytest.raises(api.InvalidAddressError):
        api.normalise_address(value)


def test_client_refuses_http_by_default() -> None:
    async def scenario() -> None:
        async with aiohttp.ClientSession() as session:
            with pytest.raises(api.InvalidAddressError):
                api.PhoneGuardClient(session, "http://127.0.0.1:1", KEY)

    run(scenario())


# --- parsing ----------------------------------------------------------------

def test_parse_state_full_and_sparse_phones() -> None:
    state = api.parse_state(SAMPLE_STATE)
    assert state.companion == "0.20.0"
    alex, sam = state.phones
    assert alex.battery == 71 and alex.app == "1.2.3"
    assert alex.boost == api.Boost(mode="home", until=1_765_000_600_000)
    assert alex.location == api.Location(lat=51.5, lon=-0.12, accuracy=12, at=1_765_000_000_000)
    assert alex.modes[0] == api.Mode(id="school", name="School")
    assert sam.location is None and sam.battery is None and sam.last_seen is None
    assert sam.override is None and sam.boost is None


def _state_with_tracking(tracking: Any) -> dict[str, Any]:
    """SAMPLE_STATE with a tracking value on the first phone (or the key left out)."""
    data = copy.deepcopy(SAMPLE_STATE)
    if tracking is not NO_KEY:
        data["phones"][0]["tracking"] = tracking
    return data


NO_KEY = object()


@pytest.mark.parametrize(
    "tracking, expected",
    [
        (NO_KEY, None),  # older companion: key absent
        (None, None),  # idle
        ({"state": "waiting", "until": None}, api.Tracking(state="waiting", until=None)),
        (
            {"state": "tracking", "until": 1_765_000_300_000},
            api.Tracking(state="tracking", until=1_765_000_300_000),
        ),
        ({"state": "stopping", "until": 1_765_000_100_000}, api.Tracking(state="stopping", until=1_765_000_100_000)),
    ],
)
def test_parse_tracking(tracking: Any, expected: Any) -> None:
    state = api.parse_state(_state_with_tracking(tracking))
    assert state.phones[0].tracking == expected
    assert state.phones[1].tracking is None


EXTRAS = {
    "charging": True,
    "plug": "usb",
    "network": "wifi",
    "next_alarm": 1_765_100_000_000,
    "ringer": "vibrate",
    "screen_time_today_min": 95,
    "security_patch": "2026-11-01",
    "system_update_available": False,
    "app_update_available": True,
}


def test_parse_extra_fields_when_sent() -> None:
    data = copy.deepcopy(SAMPLE_STATE)
    data["phones"][0].update(EXTRAS)
    alex = api.parse_state(data).phones[0]
    assert alex.charging is True and alex.plug == "usb" and alex.network == "wifi"
    assert alex.next_alarm == 1_765_100_000_000 and alex.ringer == "vibrate"
    assert alex.screen_time_today_min == 95 and alex.security_patch == "2026-11-01"
    assert alex.system_update_available is False and alex.app_update_available is True


def test_parse_extra_fields_absent_from_older_companion() -> None:
    alex = api.parse_state(SAMPLE_STATE).phones[0]
    assert alex.charging is None and alex.plug is None and alex.network is None
    assert alex.next_alarm is None and alex.ringer is None
    assert alex.screen_time_today_min is None and alex.security_patch is None
    assert alex.system_update_available is None and alex.app_update_available is None


def test_parse_extra_fields_wrong_types_are_unknown() -> None:
    data = copy.deepcopy(SAMPLE_STATE)
    data["phones"][0].update(
        {"charging": "yes", "system_update_available": 1, "app_update_available": None, "plug": None}
    )
    alex = api.parse_state(data).phones[0]
    assert alex.charging is None
    assert alex.system_update_available is None
    assert alex.app_update_available is None
    assert alex.plug is None


def test_parse_tracking_malformed_is_invalid_response() -> None:
    with pytest.raises(api.InvalidResponseError):
        api.parse_state(_state_with_tracking({"until": 5}))


@pytest.mark.parametrize("bad", [None, [], {"version": 1}, {"version": 1, "companion": "x", "phones": [{"id": "a"}]}])
def test_parse_state_rejects_malformed(bad: Any) -> None:
    with pytest.raises(api.InvalidResponseError):
        api.parse_state(bad)


# --- HTTP behaviour against a local server --------------------------------

def test_get_state_sends_bearer_key_and_parses() -> None:
    seen: list[dict[str, Any]] = []

    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        state = await client.get_state()
        assert [p.id for p in state.phones] == ["phone-a", "phone b/odd"]

    run(with_server(make_app(seen), scenario))
    assert seen == [{"method": "GET", "path": "/api/ha/v1/state", "auth": f"Bearer {KEY}"}]


def test_set_mode_posts_id_and_quotes_path() -> None:
    seen: list[dict[str, Any]] = []

    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        await client.set_mode("phone-a", "home")
        await client.set_mode("phone b/odd", None)

    run(with_server(make_app(seen), scenario))
    assert seen[0]["body"] == {"mode": "home"}
    assert seen[0]["path"] == "/api/ha/v1/phones/phone-a/mode"
    assert seen[1]["body"] == {"mode": None}
    assert seen[1]["path"] == "/api/ha/v1/phones/phone%20b%2Fodd/mode"


@pytest.mark.parametrize(
    "status, error_type",
    [
        (401, api.AuthError),
        (403, api.ReadOnlyKeyError),
        (404, api.NotFoundError),
        (400, api.RequestRejectedError),
        (500, api.PhoneGuardError),
    ],
)
def test_status_codes_map_to_typed_errors(status: int, error_type: type) -> None:
    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        with pytest.raises(error_type, match=f"boom {status}"):
            await client.get_state()

    run(with_server(make_app([], {"state": status}), scenario))


def test_set_tracking_posts_minutes_and_quotes_path() -> None:
    seen: list[dict[str, Any]] = []

    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        await client.set_tracking("phone-a", 5)
        await client.set_tracking("phone b/odd", 0)

    run(with_server(make_app(seen), scenario))
    assert seen[0] == {
        "method": "POST",
        "path": "/api/ha/v1/phones/phone-a/track",
        "auth": f"Bearer {KEY}",
        "body": {"minutes": 5},
    }
    assert seen[1]["body"] == {"minutes": 0}
    assert seen[1]["path"] == "/api/ha/v1/phones/phone%20b%2Fodd/track"


@pytest.mark.parametrize(
    "status, error_type",
    [
        (403, api.ReadOnlyKeyError),
        (404, api.NotFoundError),
        (400, api.RequestRejectedError),
        (429, api.RateLimitedError),
        (500, api.PhoneGuardError),
    ],
)
def test_set_tracking_status_codes_map_to_typed_errors(status: int, error_type: type) -> None:
    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        with pytest.raises(error_type, match=f"boom {status}"):
            await client.set_tracking("phone-a", 5)

    run(with_server(make_app([], {"track": status}), scenario))


def test_set_tracking_without_ok_is_invalid_response() -> None:
    async def track(request: web.Request) -> web.Response:
        return web.json_response({"started": True})

    app = web.Application()
    app.router.add_post("/api/ha/v1/phones/{id}/track", track)

    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        with pytest.raises(api.InvalidResponseError):
            await client.set_tracking("phone-a", 5)

    run(with_server(app, scenario))


def test_ring_posts_empty_body() -> None:
    seen: list[dict[str, Any]] = []

    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        await client.ring("phone b/odd")

    run(with_server(make_app(seen), scenario))
    assert seen[0]["path"] == "/api/ha/v1/phones/phone%20b%2Fodd/ring"
    assert seen[0]["body"] == {}


def test_send_message_posts_text_and_optional_title() -> None:
    seen: list[dict[str, Any]] = []

    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        await client.send_message("phone-a", "Dinner is ready")
        await client.send_message("phone-a", "Dinner is ready", "Home")

    run(with_server(make_app(seen), scenario))
    assert seen[0]["path"] == "/api/ha/v1/phones/phone-a/message"
    assert seen[0]["body"] == {"message": "Dinner is ready"}
    assert seen[1]["body"] == {"message": "Dinner is ready", "title": "Home"}


@pytest.mark.parametrize("route", ["ring", "message"])
@pytest.mark.parametrize(
    "status, error_type",
    [
        (403, api.ReadOnlyKeyError),
        (404, api.NotFoundError),
        (400, api.RequestRejectedError),
        (429, api.RateLimitedError),
    ],
)
def test_ring_and_message_status_codes(route: str, status: int, error_type: type) -> None:
    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        with pytest.raises(error_type):
            if route == "ring":
                await client.ring("phone-a")
            else:
                await client.send_message("phone-a", "hi")

    run(with_server(make_app([], {route: status}), scenario))


def test_403_on_set_mode_is_read_only_error() -> None:
    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        with pytest.raises(api.ReadOnlyKeyError):
            await client.set_mode("phone-a", "home")

    run(with_server(make_app([], {"mode": 403}), scenario))


def test_429_carries_retry_after() -> None:
    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        with pytest.raises(api.RateLimitedError) as info:
            await client.get_state()
        assert info.value.retry_after == 42.0

    run(with_server(make_app([], {"state": 429}), scenario))


def test_non_json_success_is_invalid_response() -> None:
    async def html(request: web.Request) -> web.Response:
        return web.Response(text="<html>not json</html>", content_type="text/html")

    app = web.Application()
    app.router.add_get("/api/ha/v1/state", html)

    async def scenario(session: aiohttp.ClientSession, base: str) -> None:
        client = api.PhoneGuardClient(session, base, KEY, allow_insecure=True)
        with pytest.raises(api.InvalidResponseError):
            await client.get_state()

    run(with_server(app, scenario))


def test_unreachable_companion_is_cannot_connect() -> None:
    with socket.socket() as sock:
        sock.bind(("127.0.0.1", 0))
        port = sock.getsockname()[1]  # nothing listens here once the socket closes

    async def scenario() -> None:
        async with aiohttp.ClientSession() as session:
            client = api.PhoneGuardClient(session, f"http://127.0.0.1:{port}", KEY, allow_insecure=True)
            with pytest.raises(api.CannotConnectError):
                await client.get_state()

    run(scenario())
