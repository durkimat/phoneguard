"""Charging and update flags for each phone."""

from __future__ import annotations

from collections.abc import Callable
from dataclasses import dataclass
from typing import Any

from homeassistant.components.binary_sensor import (
    BinarySensorDeviceClass,
    BinarySensorEntity,
    BinarySensorEntityDescription,
)
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from .api import Phone
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator
from .entity import PhoneGuardEntity, async_add_phone_entities


@dataclass(frozen=True, kw_only=True)
class PhoneGuardBinarySensorDescription(BinarySensorEntityDescription):
    value_fn: Callable[[Phone], bool | None]
    attributes_fn: Callable[[Phone], dict[str, Any]] | None = None


def _plug_attributes(phone: Phone) -> dict[str, Any]:
    return {} if phone.plug is None else {"plug": phone.plug}


SENSORS: tuple[PhoneGuardBinarySensorDescription, ...] = (
    PhoneGuardBinarySensorDescription(
        key="charging",
        translation_key="charging",
        device_class=BinarySensorDeviceClass.BATTERY_CHARGING,
        value_fn=lambda phone: phone.charging,
        attributes_fn=_plug_attributes,
    ),
    PhoneGuardBinarySensorDescription(
        key="system_update_available",
        translation_key="system_update_available",
        device_class=BinarySensorDeviceClass.UPDATE,
        value_fn=lambda phone: phone.system_update_available,
    ),
    PhoneGuardBinarySensorDescription(
        key="app_update_available",
        translation_key="app_update_available",
        device_class=BinarySensorDeviceClass.UPDATE,
        value_fn=lambda phone: phone.app_update_available,
    ),
)


async def async_setup_entry(
    hass: HomeAssistant,
    entry: PhoneGuardConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Add the binary sensors for every phone, including phones that appear later."""
    async_add_phone_entities(
        entry,
        async_add_entities,
        lambda coordinator, phone_id: [
            PhoneGuardBinarySensor(coordinator, phone_id, description)
            for description in SENSORS
        ],
    )


class PhoneGuardBinarySensor(PhoneGuardEntity, BinarySensorEntity):
    entity_description: PhoneGuardBinarySensorDescription

    def __init__(
        self,
        coordinator: PhoneGuardCoordinator,
        phone_id: str,
        description: PhoneGuardBinarySensorDescription,
    ) -> None:
        super().__init__(coordinator, phone_id, description.key)
        self.entity_description = description

    @property
    def is_on(self) -> bool | None:
        phone = self.phone
        return self.entity_description.value_fn(phone) if phone else None

    @property
    def extra_state_attributes(self) -> dict[str, Any]:
        phone = self.phone
        fn = self.entity_description.attributes_fn
        return fn(phone) if phone and fn else {}
