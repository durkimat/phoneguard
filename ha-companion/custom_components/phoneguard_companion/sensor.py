"""Battery, last seen, current mode and tracking state for each phone."""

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
from homeassistant.const import PERCENTAGE, EntityCategory, UnitOfTime
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity_platform import AddEntitiesCallback
from homeassistant.util import dt as dt_util

from .api import Phone
from .const import NETWORK_STATES, RINGER_STATES, TRACKING_STATES
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator
from .entity import PhoneGuardEntity, async_add_phone_entities


@dataclass(frozen=True, kw_only=True)
class PhoneGuardSensorDescription(SensorEntityDescription):
    value_fn: Callable[[Phone], Any]


def _ms_to_datetime(ms: int | None) -> datetime | None:
    return None if ms is None else dt_util.utc_from_timestamp(ms / 1000)


def _enum(value: str | None, allowed: tuple[str, ...]) -> str | None:
    """A value the sensor does not list is shown as unknown, not as an error."""
    return value if value in allowed else None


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
    PhoneGuardSensorDescription(
        key="network",
        translation_key="network",
        device_class=SensorDeviceClass.ENUM,
        options=list(NETWORK_STATES),
        value_fn=lambda phone: _enum(phone.network, NETWORK_STATES),
    ),
    PhoneGuardSensorDescription(
        key="next_alarm",
        translation_key="next_alarm",
        device_class=SensorDeviceClass.TIMESTAMP,
        value_fn=lambda phone: _ms_to_datetime(phone.next_alarm),
    ),
    PhoneGuardSensorDescription(
        key="ringer",
        translation_key="ringer",
        device_class=SensorDeviceClass.ENUM,
        options=list(RINGER_STATES),
        value_fn=lambda phone: _enum(phone.ringer, RINGER_STATES),
    ),
    PhoneGuardSensorDescription(
        key="screen_time_today",
        translation_key="screen_time_today",
        device_class=SensorDeviceClass.DURATION,
        native_unit_of_measurement=UnitOfTime.MINUTES,
        state_class=SensorStateClass.TOTAL_INCREASING,
        value_fn=lambda phone: phone.screen_time_today_min,
    ),
    PhoneGuardSensorDescription(
        key="security_patch",
        translation_key="security_patch",
        entity_category=EntityCategory.DIAGNOSTIC,
        value_fn=lambda phone: phone.security_patch,
    ),
    PhoneGuardSensorDescription(
        key="app_version",
        translation_key="app_version",
        entity_category=EntityCategory.DIAGNOSTIC,
        value_fn=lambda phone: phone.app,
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
            *(PhoneGuardSensor(coordinator, phone_id, description) for description in SENSORS),
            PhoneGuardTrackingSensor(coordinator, phone_id),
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


class PhoneGuardTrackingSensor(PhoneGuardEntity, SensorEntity):
    """off, waiting, tracking or stopping. The "until" attribute is when tracking ends, if known."""

    _attr_translation_key = "tracking"
    _attr_device_class = SensorDeviceClass.ENUM
    _attr_options = list(TRACKING_STATES)

    def __init__(self, coordinator: PhoneGuardCoordinator, phone_id: str) -> None:
        super().__init__(coordinator, phone_id, "tracking")

    @property
    def native_value(self) -> str | None:
        phone = self.phone
        if phone is None:
            return None
        if phone.tracking is None:
            return "off"
        return phone.tracking.state if phone.tracking.state in TRACKING_STATES else None

    @property
    def extra_state_attributes(self) -> dict[str, str]:
        phone = self.phone
        if phone and phone.tracking and phone.tracking.until is not None:
            return {"until": _ms_to_datetime(phone.tracking.until).isoformat()}
        return {}
