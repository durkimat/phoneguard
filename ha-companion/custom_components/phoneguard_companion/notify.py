"""The Message notify entity: send a short message to a phone.

Use it from automations with notify.send_message, targeting the phone's Message entity.
The title, if given, is shown as the sender line on the phone.
"""

from __future__ import annotations

from typing import Any

from homeassistant.components.notify import NotifyEntity
from homeassistant.core import HomeAssistant
from homeassistant.exceptions import HomeAssistantError
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from .api import PhoneGuardError
from .const import MAX_MESSAGE_LENGTH
from .coordinator import PhoneGuardConfigEntry, PhoneGuardCoordinator
from .entity import PhoneGuardEntity, async_add_phone_entities, companion_action_error


async def async_setup_entry(
    hass: HomeAssistant,
    entry: PhoneGuardConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Add a Message entity for every phone, including phones that appear later."""
    async_add_phone_entities(
        entry,
        async_add_entities,
        lambda coordinator, phone_id: [PhoneGuardMessageNotify(coordinator, phone_id)],
    )


class PhoneGuardMessageNotify(PhoneGuardEntity, NotifyEntity):
    _attr_translation_key = "message"

    def __init__(self, coordinator: PhoneGuardCoordinator, phone_id: str) -> None:
        super().__init__(coordinator, phone_id, "message")

    async def async_send_message(
        self, message: str, title: str | None = None, **kwargs: Any
    ) -> None:
        if not message.strip():
            raise HomeAssistantError("The message is empty.")
        if len(message) > MAX_MESSAGE_LENGTH:
            raise HomeAssistantError(
                f"The message is {len(message)} characters; the limit is "
                f"{MAX_MESSAGE_LENGTH}."
            )
        if self.phone is None:
            raise HomeAssistantError("The companion no longer lists this phone")

        sender = title.strip() if title and title.strip() else None
        try:
            await self.coordinator.client.send_message(self._phone_id, message, sender)
        except PhoneGuardError as err:
            raise companion_action_error(
                err,
                unsupported="messages",
                failed="send the message",
                rate_limited="The phone already has 5 messages waiting. Try again once it has read them.",
            ) from err
