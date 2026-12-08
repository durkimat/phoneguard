"""One GPS device tracker per phone. Attach it to a Person to see where they are."""

from __future__ import annotations

from homeassistant.components.device_tracker import SourceType, TrackerEntity
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity_platform import AddEntitiesCallback
from homeassistant.util import dt as dt_util

from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator
from .entity import PhoneGuardEntity, async_add_phone_entities


async def async_setup_entry(
    hass: HomeAssistant,
    entry: PhoneGuardConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Add a tracker for every phone, including phones that appear later."""
    async_add_phone_entities(
        entry,
        async_add_entities,
        lambda coordinator, phone_id: [PhoneGuardTracker(coordinator, phone_id)],
    )


class PhoneGuardTracker(PhoneGuardEntity, TrackerEntity):
    """Position of one phone. With no position reported, the state is unknown."""

    _attr_name = None  # take the device name, so the entity is the phone itself
    _attr_source_type = SourceType.GPS
    _attr_entity_category = None  # explicit: the tracker is a primary entity, not diagnostic

    def __init__(self, coordinator: PhoneGuardCoordinator, phone_id: str) -> None:
        super().__init__(coordinator, phone_id, "location")

    @property
    def latitude(self) -> float | None:
        phone = self.phone
        return phone.location.lat if phone and phone.location else None

    @property
    def longitude(self) -> float | None:
        phone = self.phone
        return phone.location.lon if phone and phone.location else None

    @property
    def extra_state_attributes(self) -> dict[str, str]:
        phone = self.phone
        if phone and phone.location:
            taken = dt_util.utc_from_timestamp(phone.location.at / 1000)
            return {"position_taken": taken.isoformat()}
        return {}

    @property
    def location_accuracy(self) -> float:
        phone = self.phone
        if phone and phone.location and phone.location.accuracy is not None:
            return float(phone.location.accuracy)
        return 0.0
