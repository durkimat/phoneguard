"""Track now and Stop tracking buttons, one pair per phone."""

from __future__ import annotations

from collections.abc import Callable

from homeassistant.components.button import ButtonEntity
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from .api import PhoneGuardError
from .const import STOP_TRACKING_MINUTES, TRACK_NOW_MINUTES
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator
from .entity import PhoneGuardEntity, async_add_phone_entities, companion_action_error


async def async_setup_entry(
    hass: HomeAssistant,
    entry: PhoneGuardConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Add the buttons for every phone, including phones that appear later."""
    async_add_phone_entities(
        entry,
        async_add_entities,
        lambda coordinator, phone_id: [
            PhoneGuardTrackingButton(
                coordinator, phone_id, "track_now", "Track now", TRACK_NOW_MINUTES
            ),
            PhoneGuardTrackingButton(
                coordinator, phone_id, "stop_tracking", "Stop tracking", STOP_TRACKING_MINUTES
            ),
            PhoneGuardRingButton(coordinator, phone_id),
        ],
    )


class PhoneGuardTrackingButton(PhoneGuardEntity, ButtonEntity):
    """Asks the companion to start tracking for a few minutes, or to stop."""

    def __init__(
        self,
        coordinator: PhoneGuardCoordinator,
        phone_id: str,
        key: str,
        name: str,
        minutes: int,
    ) -> None:
        super().__init__(coordinator, phone_id, key)
        self._attr_name = name
        self._minutes = minutes

    async def async_press(self) -> None:
        phone = self.phone
        if phone is None:
            raise HomeAssistantError("The companion no longer lists this phone")

        try:
            await self.coordinator.client.set_tracking(self._phone_id, self._minutes)
        except PhoneGuardError as err:
            raise companion_action_error(
                err, unsupported="tracking", failed="change tracking"
            ) from err

        await self.coordinator.async_refresh()


class PhoneGuardRingButton(PhoneGuardEntity, ButtonEntity):
    """Makes the phone ring loudly, even when it is on silent."""

    _attr_translation_key = "ring_phone"

    def __init__(self, coordinator: PhoneGuardCoordinator, phone_id: str) -> None:
        super().__init__(coordinator, phone_id, "ring_phone")

    async def async_press(self) -> None:
        phone = self.phone
        if phone is None:
            raise HomeAssistantError("The companion no longer lists this phone")
        try:
            await self.coordinator.client.ring(self._phone_id)
        except PhoneGuardError as err:
            raise companion_action_error(
                err, unsupported="ringing phones", failed="ring the phone"
            ) from err
