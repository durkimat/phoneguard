"""Shared base for the per-phone entities."""

from __future__ import annotations

from collections.abc import Callable

from homeassistant.core import callback
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.device_registry import DeviceInfo
from homeassistant.helpers.entity_platform import AddEntitiesCallback
from homeassistant.helpers.update_coordinator import CoordinatorEntity

from .api import (
    NotFoundError,
    Phone,
    PhoneGuardError,
    RateLimitedError,
    ReadOnlyKeyError,
    RequestRejectedError,
)
from .const import DOMAIN, MANUFACTURER
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator

READ_ONLY_MESSAGE = (
    "This access key is read-only. Create a key with write access on the "
    "Phone Guard parent page and reauthenticate the integration."
)


def companion_action_error(
    err: PhoneGuardError,
    *,
    unsupported: str,
    failed: str,
    rate_limited: str = "The companion is rate limiting requests. Try again shortly.",
) -> HomeAssistantError:
    """Turn a client error from a phone action into a message for the user.

    ``unsupported`` completes "does not support ... yet" and ``failed`` completes
    "Could not ..." (for example "ring the phone").
    """
    if isinstance(err, ReadOnlyKeyError):
        return HomeAssistantError(READ_ONLY_MESSAGE)
    if isinstance(err, NotFoundError):
        return HomeAssistantError(
            f"This companion does not support {unsupported} yet. Update the companion to "
            "0.21.0 or newer, then try again."
        )
    if isinstance(err, RateLimitedError):
        return HomeAssistantError(rate_limited)
    if isinstance(err, RequestRejectedError):
        return HomeAssistantError(f"The companion rejected the request: {err}")
    return HomeAssistantError(f"Could not {failed}: {err}")


class PhoneGuardEntity(CoordinatorEntity[PhoneGuardCoordinator]):
    """An entity belonging to one phone's device."""

    _attr_has_entity_name = True

    def __init__(self, coordinator: PhoneGuardCoordinator, phone_id: str, key: str) -> None:
        super().__init__(coordinator)
        self._phone_id = phone_id
        self._attr_unique_id = f"{phone_id}_{key}"

    @property
    def phone(self) -> Phone | None:
        """The latest data for this phone, or None if the companion no longer lists it."""
        if self.coordinator.data is None:
            return None
        return next(
            (phone for phone in self.coordinator.data.phones if phone.id == self._phone_id),
            None,
        )

    @property
    def available(self) -> bool:
        return super().available and self.phone is not None

    @property
    def device_info(self) -> DeviceInfo:
        phone = self.phone
        return DeviceInfo(
            identifiers={(DOMAIN, self._phone_id)},
            name=phone.name if phone else self._phone_id,
            manufacturer=MANUFACTURER,
            model=phone.model if phone else None,
            sw_version=phone.app if phone else None,
        )


@callback
def async_add_phone_entities(
    entry: PhoneGuardConfigEntry,
    async_add_entities: AddEntitiesCallback,
    build: Callable[[PhoneGuardCoordinator, str], list],
) -> None:
    """Create entities for every phone now, and for any phone that appears later."""
    coordinator = entry.runtime_data
    known: set[str] = set()

    @callback
    def _add_new_phones() -> None:
        if coordinator.data is None:
            return
        new_ids = [p.id for p in coordinator.data.phones if p.id not in known]
        if not new_ids:
            return
        known.update(new_ids)
        async_add_entities(
            entity for phone_id in new_ids for entity in build(coordinator, phone_id)
        )

    _add_new_phones()
    entry.async_on_unload(coordinator.async_add_listener(_add_new_phones))
