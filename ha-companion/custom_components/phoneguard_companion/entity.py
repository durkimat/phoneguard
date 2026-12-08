"""Shared base for the per-phone entities."""

from __future__ import annotations

from collections.abc import Callable

from homeassistant.core import callback
from homeassistant.helpers.device_registry import DeviceInfo
from homeassistant.helpers.entity_platform import AddEntitiesCallback
from homeassistant.helpers.update_coordinator import CoordinatorEntity

from .api import Phone
from .const import DOMAIN, MANUFACTURER
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator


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
