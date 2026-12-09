"""Phone Guard companion: read phones' state, and set mode, tracking, ringing and messages."""

from __future__ import annotations

from pathlib import Path

from homeassistant.const import Platform
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import ConfigEntryError
from homeassistant.helpers.aiohttp_client import async_get_clientsession

from .api import InvalidAddressError, PhoneGuardClient
from .const import CONF_ACCESS_KEY, CONF_ADDRESS, DOMAIN
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator

CARD_URL = "/phoneguard_companion/phoneguard-card.js"
CARD_FILE = Path(__file__).parent / "frontend" / "phoneguard-card.js"
CARD_LOADED = f"{DOMAIN}_card_loaded"


async def _async_register_card(hass: HomeAssistant) -> None:
    """Serve the Phone Guard card and load it in the dashboards, once."""
    if hass.data.get(CARD_LOADED):
        return
    if "http" not in hass.config.components or "frontend" not in hass.config.components:
        return  # No dashboards here (for example, a headless test setup).
    hass.data[CARD_LOADED] = True
    from homeassistant.components import frontend
    from homeassistant.components.http import StaticPathConfig

    await hass.http.async_register_static_paths(
        [StaticPathConfig(CARD_URL, str(CARD_FILE), cache_headers=False)]
    )
    frontend.add_extra_js_url(hass, CARD_URL)


PLATFORMS: list[Platform] = [
    Platform.BINARY_SENSOR,
    Platform.BUTTON,
    Platform.DEVICE_TRACKER,
    Platform.NOTIFY,
    Platform.SELECT,
    Platform.SENSOR,
]


async def async_setup_entry(hass: HomeAssistant, entry: PhoneGuardConfigEntry) -> bool:
    """Set up one companion."""
    try:
        client = PhoneGuardClient(
            async_get_clientsession(hass),
            entry.data[CONF_ADDRESS],
            entry.data[CONF_ACCESS_KEY],
        )
    except InvalidAddressError as err:
        raise ConfigEntryError("The stored companion address is not valid") from err

    coordinator = PhoneGuardCoordinator(hass, entry, client)
    await coordinator.async_config_entry_first_refresh()
    entry.runtime_data = coordinator

    await _async_register_card(hass)
    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    return True


async def async_unload_entry(hass: HomeAssistant, entry: PhoneGuardConfigEntry) -> bool:
    """Unload one companion."""
    return await hass.config_entries.async_unload_platforms(entry, PLATFORMS)
