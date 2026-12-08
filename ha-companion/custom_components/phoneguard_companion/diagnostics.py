"""Diagnostics download. The access key, address, names and locations are redacted."""

from __future__ import annotations

from dataclasses import asdict
from typing import Any

from homeassistant.components.diagnostics import async_redact_data
from homeassistant.core import HomeAssistant

from .const import CONF_ACCESS_KEY, CONF_ADDRESS
from .coordinator import PhoneGuardConfigEntry

TO_REDACT = {
    CONF_ACCESS_KEY,
    CONF_ADDRESS,
    "name",
    "mode_name",
    "modes",
    "location",
    "next_alarm",
}


async def async_get_config_entry_diagnostics(
    hass: HomeAssistant, entry: PhoneGuardConfigEntry
) -> dict[str, Any]:
    coordinator = entry.runtime_data
    state = coordinator.data
    return async_redact_data(
        {
            "entry": dict(entry.data),
            "last_update_success": coordinator.last_update_success,
            "update_interval_seconds": coordinator.update_interval.total_seconds(),
            "version": state.version if state else None,
            "companion": state.companion if state else None,
            "phones": [asdict(phone) for phone in state.phones] if state else [],
        },
        TO_REDACT,
    )
