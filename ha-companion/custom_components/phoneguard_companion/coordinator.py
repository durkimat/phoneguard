"""Polls the companion every minute (every 15 s while tracking) and backs off when asked to slow down."""

from __future__ import annotations

import logging
from datetime import timedelta

from homeassistant.config_entries import ConfigEntry
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import ConfigEntryAuthFailed
from homeassistant.helpers.update_coordinator import DataUpdateCoordinator, UpdateFailed

from .api import AuthError, PhoneGuardClient, PhoneGuardError, RateLimitedError, State
from .const import DOMAIN, MAX_BACKOFF, SCAN_INTERVAL, TRACKING_SCAN_INTERVAL

_LOGGER = logging.getLogger(__name__)

type PhoneGuardConfigEntry = ConfigEntry[PhoneGuardCoordinator]


def _interval_for(state: State) -> timedelta:
    """Poll faster while a phone is waiting for, or doing, a tracking session."""
    if any(phone.tracking is not None for phone in state.phones):
        return TRACKING_SCAN_INTERVAL
    return SCAN_INTERVAL


class PhoneGuardCoordinator(DataUpdateCoordinator[State]):
    """Holds the latest state of every phone."""

    config_entry: PhoneGuardConfigEntry

    def __init__(
        self, hass: HomeAssistant, entry: PhoneGuardConfigEntry, client: PhoneGuardClient
    ) -> None:
        super().__init__(
            hass,
            _LOGGER,
            config_entry=entry,
            name=DOMAIN,
            update_interval=SCAN_INTERVAL,
        )
        self.client = client

    async def _async_update_data(self) -> State:
        try:
            state = await self.client.get_state()
        except AuthError as err:
            raise ConfigEntryAuthFailed("The access key was rejected") from err
        except RateLimitedError as err:
            self._back_off(err.retry_after)
            raise UpdateFailed("Rate limited by the companion, backing off") from err
        except PhoneGuardError as err:
            raise UpdateFailed(str(err)) from err

        self.update_interval = _interval_for(state)
        return state

    def _back_off(self, retry_after: float | None) -> None:
        """Double the poll interval (capped), or honour Retry-After if it is longer."""
        doubled = min(self.update_interval * 2, MAX_BACKOFF)
        wanted = timedelta(seconds=retry_after or 0)
        self.update_interval = max(doubled, wanted, SCAN_INTERVAL)
        _LOGGER.warning("Companion rate limit hit; next poll in %s", self.update_interval)
