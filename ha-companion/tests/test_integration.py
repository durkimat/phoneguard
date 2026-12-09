"""Tests for the Phone Guard companion integration, run inside Home Assistant.

The companion's HTTP API is mocked with aioclient_mock, so nothing leaves the test
process. Requires pytest-homeassistant-custom-component (see the README).
"""

from __future__ import annotations

import copy
import json
from datetime import timedelta
from typing import Any

import pytest
from homeassistant import config_entries
from homeassistant.config_entries import ConfigEntryState
from homeassistant.const import (
    ATTR_GPS_ACCURACY,
    ATTR_LATITUDE,
    ATTR_LONGITUDE,
    STATE_UNAVAILABLE,
    STATE_UNKNOWN,
)
from homeassistant.const import EntityCategory
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers import device_registry as dr
from homeassistant.helpers import entity_registry as er
from homeassistant.util import dt as dt_util
from pytest_homeassistant_custom_component.common import (
    MockConfigEntry,
    async_fire_time_changed,
)
from pytest_homeassistant_custom_component.test_util.aiohttp import AiohttpClientMocker

from custom_components.phoneguard_companion import diagnostics
from custom_components.phoneguard_companion.const import (
    CONF_ACCESS_KEY,
    CONF_ADDRESS,
    DOMAIN,
    FOLLOW_TIMETABLE,
    SCAN_INTERVAL,
    STOP_TRACKING_MINUTES,
    TRACK_NOW_MINUTES,
    TRACKING_SCAN_INTERVAL,
)

ADDRESS = "https://pg.example.workers.dev"
BASE = f"{ADDRESS}/api/ha/v1"
STATE_URL = f"{BASE}/state"
KEY = "pgk_test_secret_key"
NEW_KEY = "pgk_new_secret_key"

LAT_A, LON_A = 51.5007, -0.1246
LAST_SEEN_MS = 1_796_000_000_000
MODES = [{"id": "work", "name": "Work"}, {"id": "home", "name": "Home"}]


def make_phone(
    pid: str,
    name: str,
    *,
    location: bool = True,
    battery: int = 80,
    override: str | None = None,
) -> dict[str, Any]:
    return {
        "id": pid,
        "name": name,
        "model": "Pixel 9",
        "app": "1.2.0",
        "last_seen": LAST_SEEN_MS,
        "battery": battery,
        "mode": "work",
        "mode_name": "Work",
        "modes": copy.deepcopy(MODES),
        "override": override,
        "boost": None,
        "location": {"lat": LAT_A, "lon": LON_A, "accuracy": 12, "at": LAST_SEEN_MS}
        if location
        else None,
    }


def make_state(*phones: dict[str, Any]) -> dict[str, Any]:
    return {"version": 1, "companion": "0.20.0", "phones": list(phones)}


PHONE_A = make_phone("phone-a", "Alex's phone", battery=80)
PHONE_B = make_phone("phone-b", "Sam's phone", location=False, battery=45)
PHONE_C = make_phone("phone-c", "Kim's phone", battery=20)
STATE_AB = make_state(PHONE_A, PHONE_B)


def mode_url(phone_id: str) -> str:
    return f"{BASE}/phones/{phone_id}/mode"


def track_url(phone_id: str) -> str:
    return f"{BASE}/phones/{phone_id}/track"


UNTIL_MS = 1_796_000_300_000


def with_tracking(phone: dict[str, Any], tracking: dict[str, Any] | None) -> dict[str, Any]:
    """A copy of ``phone`` with its tracking value set (None means idle)."""
    data = copy.deepcopy(phone)
    data["tracking"] = tracking
    return data


def posts_to(aioclient_mock: AiohttpClientMocker, url: str) -> list[Any]:
    return [call for call in aioclient_mock.mock_calls if call[0] == "POST" and str(call[1]) == url]


def entity_id(hass: HomeAssistant, platform: str, phone_id: str, key: str) -> str | None:
    return er.async_get(hass).async_get_entity_id(platform, DOMAIN, f"{phone_id}_{key}")


def new_entry(hass: HomeAssistant, *, unique_id: str = ADDRESS) -> MockConfigEntry:
    entry = MockConfigEntry(
        domain=DOMAIN,
        title="Phone Guard",
        data={CONF_ADDRESS: ADDRESS, CONF_ACCESS_KEY: KEY},
        unique_id=unique_id,
    )
    entry.add_to_hass(hass)
    return entry


async def setup_entry(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, state: dict[str, Any] = STATE_AB
) -> MockConfigEntry:
    aioclient_mock.get(STATE_URL, json=state)
    entry = new_entry(hass)
    assert await hass.config_entries.async_setup(entry.entry_id)
    await hass.async_block_till_done()
    assert entry.state is ConfigEntryState.LOADED
    return entry


async def poll_now(hass: HomeAssistant) -> None:
    """Advance time by one poll interval so the coordinator refreshes."""
    async_fire_time_changed(hass, dt_util.utcnow() + SCAN_INTERVAL + timedelta(seconds=5))
    await hass.async_block_till_done()


# --- config flow -----------------------------------------------------------


async def test_config_flow_success(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    aioclient_mock.get(STATE_URL, json=STATE_AB)

    result = await hass.config_entries.flow.async_init(
        DOMAIN, context={"source": config_entries.SOURCE_USER}
    )
    assert result["type"] == "form"
    assert result["step_id"] == "user"

    result = await hass.config_entries.flow.async_configure(
        result["flow_id"], {CONF_ADDRESS: ADDRESS, CONF_ACCESS_KEY: KEY}
    )
    assert result["type"] == "create_entry"
    assert result["title"] == "Phone Guard (pg.example.workers.dev)"
    assert result["data"] == {CONF_ADDRESS: ADDRESS, CONF_ACCESS_KEY: KEY}
    await hass.async_block_till_done()


async def test_config_flow_bad_key(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    aioclient_mock.get(STATE_URL, status=401, json={"error": "unknown key"})

    result = await hass.config_entries.flow.async_init(
        DOMAIN, context={"source": config_entries.SOURCE_USER}
    )
    result = await hass.config_entries.flow.async_configure(
        result["flow_id"], {CONF_ADDRESS: ADDRESS, CONF_ACCESS_KEY: "pgk_wrong"}
    )
    assert result["type"] == "form"
    assert result["errors"] == {"base": "invalid_auth"}


async def test_config_flow_rejects_non_https(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    result = await hass.config_entries.flow.async_init(
        DOMAIN, context={"source": config_entries.SOURCE_USER}
    )
    result = await hass.config_entries.flow.async_configure(
        result["flow_id"],
        {CONF_ADDRESS: "http://pg.example.workers.dev", CONF_ACCESS_KEY: KEY},
    )
    assert result["type"] == "form"
    assert result["errors"] == {CONF_ADDRESS: "invalid_address"}
    assert aioclient_mock.call_count == 0


@pytest.mark.parametrize(
    "address",
    [
        f"{ADDRESS}/",
        "https://PG.Example.workers.dev",
        "https://pg.example.workers.dev:443/",
    ],
)
async def test_config_flow_duplicate_address_aborts(
    hass: HomeAssistant,
    aioclient_mock: AiohttpClientMocker,
    enable_custom_integrations,
    address: str,
) -> None:
    aioclient_mock.get(STATE_URL, json=STATE_AB)
    new_entry(hass)

    result = await hass.config_entries.flow.async_init(
        DOMAIN, context={"source": config_entries.SOURCE_USER}
    )
    result = await hass.config_entries.flow.async_configure(
        result["flow_id"],
        {CONF_ADDRESS: address, CONF_ACCESS_KEY: KEY},
    )
    assert result["type"] == "abort"
    assert result["reason"] == "already_configured"
    assert aioclient_mock.call_count == 0


# --- entities --------------------------------------------------------------


async def test_entities_created_for_two_phones(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)

    tracker = entity_id(hass, "device_tracker", "phone-a", "location")
    state = hass.states.get(tracker)
    assert state is not None
    assert state.attributes[ATTR_LATITUDE] == pytest.approx(LAT_A)
    assert state.attributes[ATTR_LONGITUDE] == pytest.approx(LON_A)
    assert state.attributes[ATTR_GPS_ACCURACY] == 12

    assert hass.states.get(entity_id(hass, "sensor", "phone-a", "battery")).state == "80"
    last_seen = hass.states.get(entity_id(hass, "sensor", "phone-a", "last_seen"))
    assert dt_util.parse_datetime(last_seen.state) == dt_util.utc_from_timestamp(
        LAST_SEEN_MS / 1000
    )
    assert hass.states.get(entity_id(hass, "sensor", "phone-a", "current_mode")).state == "Work"

    mode = hass.states.get(entity_id(hass, "select", "phone-a", "mode"))
    assert mode.state == FOLLOW_TIMETABLE
    assert mode.attributes["options"] == [FOLLOW_TIMETABLE, "Work", "Home"]

    # Second phone, which has no location.
    assert hass.states.get(entity_id(hass, "sensor", "phone-b", "battery")).state == "45"
    assert hass.states.get(entity_id(hass, "select", "phone-b", "mode")).attributes[
        "options"
    ] == [FOLLOW_TIMETABLE, "Work", "Home"]

    devices = {
        dev.name
        for dev in dr.async_get(hass).devices.values()
        if any(domain == DOMAIN for domain, _ in dev.identifiers)
    }
    assert devices == {"Alex's phone", "Sam's phone"}


async def test_phone_without_location(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)

    tracker = hass.states.get(entity_id(hass, "device_tracker", "phone-b", "location"))
    assert tracker is not None
    assert tracker.state == STATE_UNKNOWN
    assert ATTR_LATITUDE not in tracker.attributes
    assert ATTR_LONGITUDE not in tracker.attributes


async def test_select_mode_posts_override(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(mode_url("phone-a"), json={"ok": True})
    select = entity_id(hass, "select", "phone-a", "mode")

    await hass.services.async_call(
        "select", "select_option", {"entity_id": select, "option": "Home"}, blocking=True
    )
    posts = [call for call in aioclient_mock.mock_calls if call[0] == "POST"]
    assert len(posts) == 1
    assert str(posts[0][1]) == mode_url("phone-a")
    assert posts[0][2] == {"mode": "home"}


async def test_select_follow_timetable_posts_null(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(mode_url("phone-a"), json={"ok": True})
    select = entity_id(hass, "select", "phone-a", "mode")

    await hass.services.async_call(
        "select",
        "select_option",
        {"entity_id": select, "option": FOLLOW_TIMETABLE},
        blocking=True,
    )
    posts = [call for call in aioclient_mock.mock_calls if call[0] == "POST"]
    assert len(posts) == 1
    assert posts[0][2] == {"mode": None}


async def test_select_read_only_key_raises_clear_error(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(
        mode_url("phone-a"), status=403, json={"error": "This key is read-only"}
    )
    select = entity_id(hass, "select", "phone-a", "mode")

    with pytest.raises(HomeAssistantError, match="read-only"):
        await hass.services.async_call(
            "select", "select_option", {"entity_id": select, "option": "Work"}, blocking=True
        )


async def test_new_phone_appears_after_refresh_without_reload(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    entry = await setup_entry(hass, aioclient_mock)
    runtime_before = entry.runtime_data
    assert entity_id(hass, "sensor", "phone-c", "battery") is None

    aioclient_mock.clear_requests()
    aioclient_mock.get(STATE_URL, json=make_state(PHONE_A, PHONE_B, PHONE_C))
    await poll_now(hass)

    assert entry.state is ConfigEntryState.LOADED
    assert entry.runtime_data is runtime_before
    assert hass.states.get(entity_id(hass, "sensor", "phone-c", "battery")).state == "20"
    assert entity_id(hass, "device_tracker", "phone-c", "location") is not None
    assert entity_id(hass, "select", "phone-c", "mode") is not None
    assert entity_id(hass, "sensor", "phone-c", "last_seen") is not None
    assert entity_id(hass, "sensor", "phone-c", "current_mode") is not None


async def test_removed_phone_becomes_unavailable(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    battery_b = entity_id(hass, "sensor", "phone-b", "battery")
    assert hass.states.get(battery_b).state == "45"

    aioclient_mock.clear_requests()
    aioclient_mock.get(STATE_URL, json=make_state(PHONE_A))
    await poll_now(hass)

    assert hass.states.get(battery_b).state == STATE_UNAVAILABLE
    assert hass.states.get(entity_id(hass, "select", "phone-b", "mode")).state == (
        STATE_UNAVAILABLE
    )
    # The phone that remains is still fine.
    assert hass.states.get(entity_id(hass, "sensor", "phone-a", "battery")).state == "80"


async def test_refresh_401_starts_reauth(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    entry = await setup_entry(hass, aioclient_mock)

    aioclient_mock.clear_requests()
    aioclient_mock.get(STATE_URL, status=401, json={"error": "revoked"})
    await poll_now(hass)

    # A failed refresh keeps the entry loaded; the reauth flow is what asks for a new key.
    assert entry.state is ConfigEntryState.LOADED
    flows = hass.config_entries.flow.async_progress_by_handler(DOMAIN)
    reauth = [f for f in flows if f["context"]["source"] == config_entries.SOURCE_REAUTH]
    assert len(reauth) == 1

    # Completing the reauth with a working key stores it and reloads the entry.
    aioclient_mock.clear_requests()
    aioclient_mock.get(STATE_URL, json=STATE_AB)
    result = await hass.config_entries.flow.async_configure(
        reauth[0]["flow_id"], {CONF_ACCESS_KEY: NEW_KEY}
    )
    await hass.async_block_till_done()
    assert result["type"] == "abort"
    assert result["reason"] == "reauth_successful"
    assert entry.data[CONF_ACCESS_KEY] == NEW_KEY
    assert entry.state is ConfigEntryState.LOADED


async def test_unload_entry(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    entry = await setup_entry(hass, aioclient_mock)
    battery = entity_id(hass, "sensor", "phone-a", "battery")
    assert hass.states.get(battery) is not None

    assert await hass.config_entries.async_unload(entry.entry_id)
    await hass.async_block_till_done()

    assert entry.state is ConfigEntryState.NOT_LOADED
    # Entities left in the registry show as unavailable after unload, not as live values.
    state = hass.states.get(battery)
    assert state is None or state.state == STATE_UNAVAILABLE


async def test_diagnostics_contain_no_secrets(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    entry = await setup_entry(hass, aioclient_mock)

    result = await diagnostics.async_get_config_entry_diagnostics(hass, entry)
    text = json.dumps(result, default=str)

    assert KEY not in text
    assert "pgk_" not in text
    assert "pg.example" not in text
    assert "workers.dev" not in text
    for coordinate in ("51.5007", "-0.1246", str(LAT_A), str(LON_A)):
        assert coordinate not in text
    assert "Alex" not in text
    assert "Sam" not in text
    assert "Work" not in text
    assert "Home" not in text
    assert "**REDACTED**" in text
    # Non-sensitive status is still there.
    assert result["companion"] == "0.20.0"
    assert len(result["phones"]) == 2


async def test_rate_limit_backs_off_then_recovers(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    entry = await setup_entry(hass, aioclient_mock)
    coordinator = entry.runtime_data
    assert coordinator.update_interval == SCAN_INTERVAL

    aioclient_mock.clear_requests()
    aioclient_mock.get(
        STATE_URL, status=429, json={"error": "slow down"}, headers={"Retry-After": "300"}
    )
    await poll_now(hass)
    assert coordinator.update_interval >= timedelta(seconds=300)
    assert coordinator.last_update_success is False

    aioclient_mock.clear_requests()
    aioclient_mock.get(STATE_URL, json=STATE_AB)
    # The next poll is at the backed-off interval, not the normal one.
    async_fire_time_changed(
        hass, dt_util.utcnow() + coordinator.update_interval + timedelta(seconds=5)
    )
    await hass.async_block_till_done()
    assert coordinator.last_update_success is True
    assert coordinator.update_interval == SCAN_INTERVAL


# --- tracking --------------------------------------------------------------


async def test_tracking_sensor_idle_and_old_companion(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    # PHONE_A has no tracking key at all (an older companion), so the sensor reads off.
    await setup_entry(hass, aioclient_mock)

    sensor = hass.states.get(entity_id(hass, "sensor", "phone-a", "tracking"))
    assert sensor.state == "off"
    assert "until" not in sensor.attributes
    assert sensor.attributes["options"] == ["off", "waiting", "tracking", "stopping"]


async def test_tracking_sensor_states_and_until(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    waiting = with_tracking(PHONE_A, {"state": "waiting", "until": None})
    await setup_entry(hass, aioclient_mock, make_state(waiting, PHONE_B))
    sensor_id = entity_id(hass, "sensor", "phone-a", "tracking")
    assert hass.states.get(sensor_id).state == "waiting"
    assert "until" not in hass.states.get(sensor_id).attributes

    aioclient_mock.clear_requests()
    aioclient_mock.get(
        STATE_URL,
        json=make_state(
            with_tracking(PHONE_A, {"state": "tracking", "until": UNTIL_MS}), PHONE_B
        ),
    )
    await poll_now(hass)
    state = hass.states.get(sensor_id)
    assert state.state == "tracking"
    assert dt_util.parse_datetime(state.attributes["until"]) == dt_util.utc_from_timestamp(
        UNTIL_MS / 1000
    )

    aioclient_mock.clear_requests()
    aioclient_mock.get(
        STATE_URL,
        json=make_state(with_tracking(PHONE_A, {"state": "stopping", "until": None}), PHONE_B),
    )
    await poll_now(hass)
    assert hass.states.get(sensor_id).state == "stopping"


async def test_tracker_reports_position_taken(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)

    tracker = hass.states.get(entity_id(hass, "device_tracker", "phone-a", "location"))
    assert dt_util.parse_datetime(tracker.attributes["position_taken"]) == (
        dt_util.utc_from_timestamp(LAST_SEEN_MS / 1000)
    )
    # No position, no timestamp.
    no_fix = hass.states.get(entity_id(hass, "device_tracker", "phone-b", "location"))
    assert "position_taken" not in no_fix.attributes


async def test_track_now_button_starts_tracking_and_refreshes(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.clear_requests()
    aioclient_mock.post(track_url("phone-a"), json={"ok": True})
    aioclient_mock.get(
        STATE_URL,
        json=make_state(with_tracking(PHONE_A, {"state": "waiting", "until": None}), PHONE_B),
    )
    button = entity_id(hass, "button", "phone-a", "track_now")
    assert button == "button.alex_s_phone_track_now"

    await hass.services.async_call("button", "press", {"entity_id": button}, blocking=True)

    posts = posts_to(aioclient_mock, track_url("phone-a"))
    assert len(posts) == 1
    assert posts[0][2] == {"minutes": TRACK_NOW_MINUTES}
    assert TRACK_NOW_MINUTES == 5
    # The coordinator refreshed straight away, without waiting for a poll.
    assert hass.states.get(entity_id(hass, "sensor", "phone-a", "tracking")).state == "waiting"


async def test_stop_tracking_button_posts_zero(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(track_url("phone-b"), json={"ok": True})
    button = entity_id(hass, "button", "phone-b", "stop_tracking")
    assert button == "button.sam_s_phone_stop_tracking"

    await hass.services.async_call("button", "press", {"entity_id": button}, blocking=True)

    posts = posts_to(aioclient_mock, track_url("phone-b"))
    assert len(posts) == 1
    assert posts[0][2] == {"minutes": STOP_TRACKING_MINUTES}
    assert STOP_TRACKING_MINUTES == 0


async def test_tracking_button_read_only_key_raises_clear_error(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(track_url("phone-a"), status=403, json={"error": "This key is read-only"})

    with pytest.raises(HomeAssistantError, match="read-only"):
        await hass.services.async_call(
            "button",
            "press",
            {"entity_id": entity_id(hass, "button", "phone-a", "track_now")},
            blocking=True,
        )


async def test_tracking_button_old_companion_asks_for_update(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(track_url("phone-a"), status=404, json={"error": "Not found"})

    with pytest.raises(HomeAssistantError, match="0.21.0"):
        await hass.services.async_call(
            "button",
            "press",
            {"entity_id": entity_id(hass, "button", "phone-a", "track_now")},
            blocking=True,
        )


async def test_poll_interval_is_faster_while_tracking(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    entry = await setup_entry(hass, aioclient_mock)
    coordinator = entry.runtime_data
    assert coordinator.update_interval == SCAN_INTERVAL

    aioclient_mock.clear_requests()
    aioclient_mock.get(
        STATE_URL,
        json=make_state(with_tracking(PHONE_A, {"state": "tracking", "until": UNTIL_MS}), PHONE_B),
    )
    await poll_now(hass)
    assert coordinator.update_interval == TRACKING_SCAN_INTERVAL

    # Tracking ends: the next poll goes back to the normal rate.
    aioclient_mock.clear_requests()
    aioclient_mock.get(STATE_URL, json=STATE_AB)
    async_fire_time_changed(
        hass, dt_util.utcnow() + TRACKING_SCAN_INTERVAL + timedelta(seconds=5)
    )
    await hass.async_block_till_done()
    assert coordinator.update_interval == SCAN_INTERVAL


async def test_rate_limit_while_tracking_still_backs_off(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    tracking_state = make_state(
        with_tracking(PHONE_A, {"state": "waiting", "until": None}), PHONE_B
    )
    entry = await setup_entry(hass, aioclient_mock, tracking_state)
    coordinator = entry.runtime_data
    assert coordinator.update_interval == TRACKING_SCAN_INTERVAL

    aioclient_mock.clear_requests()
    aioclient_mock.get(
        STATE_URL, status=429, json={"error": "slow down"}, headers={"Retry-After": "300"}
    )
    await poll_now(hass)
    assert coordinator.update_interval >= timedelta(seconds=300)

    # Once the companion answers again, the fast rate returns because tracking is still on.
    aioclient_mock.clear_requests()
    aioclient_mock.get(STATE_URL, json=tracking_state)
    async_fire_time_changed(
        hass, dt_util.utcnow() + coordinator.update_interval + timedelta(seconds=5)
    )
    await hass.async_block_till_done()
    assert coordinator.last_update_success is True
    assert coordinator.update_interval == TRACKING_SCAN_INTERVAL


# --- phone state, ringing and messages -------------------------------------

EXTRA_FIELDS: dict[str, Any] = {
    "charging": True,
    "plug": "usb",
    "network": "wifi",
    "next_alarm": UNTIL_MS,
    "ringer": "silent",
    "screen_time_today_min": 95,
    "security_patch": "2026-11-01",
    "system_update_available": True,
    "app_update_available": False,
}


def with_extras(phone: dict[str, Any], **extra: Any) -> dict[str, Any]:
    data = copy.deepcopy(phone)
    data.update(extra)
    return data


def state_of(hass: HomeAssistant, platform: str, phone_id: str, key: str) -> Any:
    return hass.states.get(entity_id(hass, platform, phone_id, key))


async def test_new_entities_unknown_on_older_companion(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    # PHONE_A carries none of the newer fields, so every new entity reads unknown.
    await setup_entry(hass, aioclient_mock)

    for key in ("charging", "system_update_available", "app_update_available"):
        assert state_of(hass, "binary_sensor", "phone-a", key).state == STATE_UNKNOWN
    for key in ("network", "next_alarm", "ringer", "screen_time_today", "security_patch"):
        assert state_of(hass, "sensor", "phone-a", key).state == STATE_UNKNOWN
    assert "plug" not in state_of(hass, "binary_sensor", "phone-a", "charging").attributes


async def test_new_entities_show_companion_values(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    phone = with_extras(PHONE_A, **EXTRA_FIELDS)
    await setup_entry(hass, aioclient_mock, make_state(phone, PHONE_B))

    charging = state_of(hass, "binary_sensor", "phone-a", "charging")
    assert charging.state == "on"
    assert charging.attributes["plug"] == "usb"
    assert charging.attributes["device_class"] == "battery_charging"
    assert state_of(hass, "binary_sensor", "phone-a", "system_update_available").state == "on"
    assert state_of(hass, "binary_sensor", "phone-a", "app_update_available").state == "off"
    assert state_of(hass, "binary_sensor", "phone-a", "app_update_available").attributes[
        "device_class"
    ] == "update"

    assert state_of(hass, "sensor", "phone-a", "network").state == "wifi"
    assert state_of(hass, "sensor", "phone-a", "ringer").state == "silent"
    alarm = state_of(hass, "sensor", "phone-a", "next_alarm")
    assert dt_util.parse_datetime(alarm.state) == dt_util.utc_from_timestamp(UNTIL_MS / 1000)
    screen = state_of(hass, "sensor", "phone-a", "screen_time_today")
    assert screen.state == "95"
    assert screen.attributes["unit_of_measurement"] == "min"
    assert screen.attributes["state_class"] == "total_increasing"
    assert state_of(hass, "sensor", "phone-a", "security_patch").state == "2026-11-01"
    assert state_of(hass, "sensor", "phone-a", "app_version").state == "1.2.0"


async def test_unlisted_enum_value_is_unknown(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    phone = with_extras(PHONE_A, network="satellite", ringer="loud")
    await setup_entry(hass, aioclient_mock, make_state(phone))

    assert state_of(hass, "sensor", "phone-a", "network").state == STATE_UNKNOWN
    assert state_of(hass, "sensor", "phone-a", "ringer").state == STATE_UNKNOWN


async def test_entity_categories(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    registry = er.async_get(hass)

    def category(platform: str, key: str) -> Any:
        return registry.async_get(entity_id(hass, platform, "phone-a", key)).entity_category

    assert category("sensor", "app_version") is EntityCategory.DIAGNOSTIC
    assert category("sensor", "security_patch") is EntityCategory.DIAGNOSTIC
    assert category("sensor", "battery") is None
    assert category("sensor", "network") is None
    assert category("device_tracker", "location") is None


async def test_ring_button_posts_and_reports_errors(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    button = entity_id(hass, "button", "phone-a", "ring_phone")
    assert button == "button.alex_s_phone_ring_phone"

    aioclient_mock.post(f"{BASE}/phones/phone-a/ring", json={"ok": True})
    await hass.services.async_call("button", "press", {"entity_id": button}, blocking=True)
    posts = posts_to(aioclient_mock, f"{BASE}/phones/phone-a/ring")
    assert len(posts) == 1 and posts[0][2] == {}

    aioclient_mock.clear_requests()
    aioclient_mock.post(f"{BASE}/phones/phone-a/ring", status=403, json={"error": "read-only"})
    with pytest.raises(HomeAssistantError, match="read-only"):
        await hass.services.async_call("button", "press", {"entity_id": button}, blocking=True)

    aioclient_mock.clear_requests()
    aioclient_mock.post(f"{BASE}/phones/phone-a/ring", status=404, json={"error": "Not found"})
    with pytest.raises(HomeAssistantError, match="0.21.0"):
        await hass.services.async_call("button", "press", {"entity_id": button}, blocking=True)


async def test_message_entity_sends_text_and_title(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    notify = entity_id(hass, "notify", "phone-a", "message")
    assert notify == "notify.alex_s_phone_message"
    aioclient_mock.post(f"{BASE}/phones/phone-a/message", json={"ok": True})

    await hass.services.async_call(
        "notify",
        "send_message",
        {"entity_id": notify, "message": "Dinner is ready", "title": "Home"},
        blocking=True,
    )
    posts = posts_to(aioclient_mock, f"{BASE}/phones/phone-a/message")
    assert len(posts) == 1
    assert posts[0][2] == {"message": "Dinner is ready", "title": "Home"}


async def test_message_entity_without_title_omits_it(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(f"{BASE}/phones/phone-b/message", json={"ok": True})

    await hass.services.async_call(
        "notify",
        "send_message",
        {"entity_id": entity_id(hass, "notify", "phone-b", "message"), "message": "Hi"},
        blocking=True,
    )
    posts = posts_to(aioclient_mock, f"{BASE}/phones/phone-b/message")
    assert posts[0][2] == {"message": "Hi"}


@pytest.mark.parametrize("text", ["", "   "])
async def test_message_entity_refuses_empty(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations, text: str
) -> None:
    await setup_entry(hass, aioclient_mock)
    with pytest.raises(HomeAssistantError, match="empty"):
        await hass.services.async_call(
            "notify",
            "send_message",
            {"entity_id": entity_id(hass, "notify", "phone-a", "message"), "message": text},
            blocking=True,
        )
    assert posts_to(aioclient_mock, f"{BASE}/phones/phone-a/message") == []


async def test_message_entity_refuses_over_200_characters(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    with pytest.raises(HomeAssistantError, match="limit is 200"):
        await hass.services.async_call(
            "notify",
            "send_message",
            {"entity_id": entity_id(hass, "notify", "phone-a", "message"), "message": "x" * 201},
            blocking=True,
        )
    assert posts_to(aioclient_mock, f"{BASE}/phones/phone-a/message") == []


async def test_message_rate_limit_explains_queue(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(
        f"{BASE}/phones/phone-a/message", status=429, json={"error": "full"}
    )
    with pytest.raises(HomeAssistantError, match="5 messages waiting"):
        await hass.services.async_call(
            "notify",
            "send_message",
            {"entity_id": entity_id(hass, "notify", "phone-a", "message"), "message": "hi"},
            blocking=True,
        )


async def test_message_old_companion_asks_for_update(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    await setup_entry(hass, aioclient_mock)
    aioclient_mock.post(f"{BASE}/phones/phone-a/message", status=404, json={"error": "Not found"})
    with pytest.raises(HomeAssistantError, match="0.21.0"):
        await hass.services.async_call(
            "notify",
            "send_message",
            {"entity_id": entity_id(hass, "notify", "phone-a", "message"), "message": "hi"},
            blocking=True,
        )


async def test_card_is_served_and_loaded_once(
    hass: HomeAssistant, aioclient_mock: AiohttpClientMocker, enable_custom_integrations
) -> None:
    from unittest.mock import AsyncMock, MagicMock, patch

    hass.config.components.update({"http", "frontend"})
    hass.http = MagicMock()
    hass.http.async_register_static_paths = AsyncMock()
    with patch("homeassistant.components.frontend.add_extra_js_url") as add_js:
        await setup_entry(hass, aioclient_mock)
        await setup_entry(hass, aioclient_mock)
    assert hass.http.async_register_static_paths.await_count == 1
    config = hass.http.async_register_static_paths.await_args.args[0][0]
    assert config.url_path.endswith("/phoneguard-card.js")
    add_js.assert_called_once()
