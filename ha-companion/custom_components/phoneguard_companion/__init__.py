"""Phone Guard companion: read phones' state, and set mode, tracking, ringing and messages."""

from __future__ import annotations

from homeassistant.const import Platform
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import ConfigEntryError
from homeassistant.helpers.aiohttp_client import async_get_clientsession

from .api import InvalidAddressError, PhoneGuardClient
from .const import CONF_ACCESS_KEY, CONF_ADDRESS
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator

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

    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    return True


async def async_unload_entry(hass: HomeAssistant, entry: PhoneGuardConfigEntry) -> bool:
    """Unload one companion."""
    return await hass.config_entries.async_unload_platforms(entry, PLATFORMS)
