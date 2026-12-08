"""The Mode select: override a phone's mode, or follow its timetable again."""

from __future__ import annotations

from homeassistant.components.select import SelectEntity
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from .api import PhoneGuardError, ReadOnlyKeyError
from .const import FOLLOW_TIMETABLE
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator
from .entity import PhoneGuardEntity, async_add_phone_entities


async def async_setup_entry(
    hass: HomeAssistant,
    entry: PhoneGuardConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Add a mode select for every phone, including phones that appear later."""
    async_add_phone_entities(
        entry,
        async_add_entities,
        lambda coordinator, phone_id: [PhoneGuardModeSelect(coordinator, phone_id)],
    )


class PhoneGuardModeSelect(PhoneGuardEntity, SelectEntity):
    _attr_translation_key = "mode"

    def __init__(self, coordinator: PhoneGuardCoordinator, phone_id: str) -> None:
        super().__init__(coordinator, phone_id, "mode")

    @property
    def options(self) -> list[str]:
        phone = self.phone
        if phone is None:
            return []
        return [FOLLOW_TIMETABLE, *(mode.name for mode in phone.modes)]

    @property
    def current_option(self) -> str | None:
        phone = self.phone
        if phone is None:
            return None
        if phone.override is None:
            return FOLLOW_TIMETABLE
        return next((m.name for m in phone.modes if m.id == phone.override), None)

    async def async_select_option(self, option: str) -> None:
        phone = self.phone
        if phone is None:
            raise HomeAssistantError("The companion no longer lists this phone")

        mode_id: str | None = None
        if option != FOLLOW_TIMETABLE:
            mode = next((m for m in phone.modes if m.name == option), None)
            if mode is None:
                raise HomeAssistantError(f"Unknown mode: {option}")
            mode_id = mode.id

        try:
            await self.coordinator.client.set_mode(self._phone_id, mode_id)
        except ReadOnlyKeyError as err:
            raise HomeAssistantError(
                "This access key is read-only. Create a key with write access on the "
                "Phone Guard parent page and reauthenticate the integration."
            ) from err
        except PhoneGuardError as err:
            raise HomeAssistantError(f"Could not change the mode: {err}") from err

        await self.coordinator.async_request_refresh()
