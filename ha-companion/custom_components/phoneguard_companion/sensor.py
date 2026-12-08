"""Battery, last seen and current mode for each phone."""

from __future__ import annotations

from collections.abc import Callable
from dataclasses import dataclass
from datetime import datetime
from typing import Any

from homeassistant.components.sensor import (
    SensorDeviceClass,
    SensorEntity,
    SensorEntityDescription,
    SensorStateClass,
)
from homeassistant.const import PERCENTAGE
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity_platform import AddEntitiesCallback
from homeassistant.util import dt as dt_util

from .api import Phone
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator
from .entity import PhoneGuardEntity, async_add_phone_entities


@dataclass(frozen=True, kw_only=True)
class PhoneGuardSensorDescription(SensorEntityDescription):
    value_fn: Callable[[Phone], Any]


def _ms_to_datetime(ms: int | None) -> datetime | None:
    return None if ms is None else dt_util.utc_from_timestamp(ms / 1000)


SENSORS: tuple[PhoneGuardSensorDescription, ...] = (
    PhoneGuardSensorDescription(
        key="battery",
        translation_key="battery",
        device_class=SensorDeviceClass.BATTERY,
        native_unit_of_measurement=PERCENTAGE,
        state_class=SensorStateClass.MEASUREMENT,
        value_fn=lambda phone: phone.battery,
    ),
    PhoneGuardSensorDescription(
        key="last_seen",
        translation_key="last_seen",
        device_class=SensorDeviceClass.TIMESTAMP,
        value_fn=lambda phone: _ms_to_datetime(phone.last_seen),
    ),
    PhoneGuardSensorDescription(
        key="current_mode",
        translation_key="current_mode",
        value_fn=lambda phone: phone.mode_name,
    ),
)


async def async_setup_entry(
    hass: HomeAssistant,
    entry: PhoneGuardConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Add the sensors for every phone, including phones that appear later."""
    async_add_phone_entities(
        entry,
        async_add_entities,
        lambda coordinator, phone_id: [
            PhoneGuardSensor(coordinator, phone_id, description) for description in SENSORS
        ],
    )


class PhoneGuardSensor(PhoneGuardEntity, SensorEntity):
    entity_description: PhoneGuardSensorDescription

    def __init__(
        self,
        coordinator: PhoneGuardCoordinator,
        phone_id: str,
        description: PhoneGuardSensorDescription,
    ) -> None:
        super().__init__(coordinator, phone_id, description.key)
        self.entity_description = description

    @property
    def native_value(self) -> Any:
        phone = self.phone
        return self.entity_description.value_fn(phone) if phone else None
