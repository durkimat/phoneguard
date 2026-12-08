"""Setup and reauth: ask for the companion address and an access key, then check them."""

from __future__ import annotations

from typing import Any
from urllib.parse import urlsplit

import voluptuous as vol
from homeassistant.config_entries import ConfigFlow, ConfigFlowResult
from homeassistant.helpers.aiohttp_client import async_get_clientsession
from homeassistant.helpers.selector import (
    TextSelector,
    TextSelectorConfig,
    TextSelectorType,
)

from .api import (
    AuthError,
    CannotConnectError,
    InvalidAddressError,
    PhoneGuardClient,
    PhoneGuardError,
    normalise_address,
    unique_id_for_address,
)
from .const import CONF_ACCESS_KEY, CONF_ADDRESS, DOMAIN

KEY_SELECTOR = TextSelector(TextSelectorConfig(type=TextSelectorType.PASSWORD))
USER_SCHEMA = vol.Schema(
    {
        vol.Required(CONF_ADDRESS): str,
        vol.Required(CONF_ACCESS_KEY): KEY_SELECTOR,
    }
)
REAUTH_SCHEMA = vol.Schema({vol.Required(CONF_ACCESS_KEY): KEY_SELECTOR})


class PhoneGuardConfigFlow(ConfigFlow, domain=DOMAIN):
    """Config flow for the Phone Guard companion."""

    VERSION = 1

    async def async_step_user(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        errors: dict[str, str] = {}
        if user_input is not None:
            try:
                address = normalise_address(user_input[CONF_ADDRESS])
            except InvalidAddressError:
                errors[CONF_ADDRESS] = "invalid_address"
            else:
                await self.async_set_unique_id(unique_id_for_address(address))
                self._abort_if_unique_id_configured()

                error = await self._async_check(address, user_input[CONF_ACCESS_KEY])
                if error is None:
                    host = urlsplit(address).hostname
                    return self.async_create_entry(
                        title=f"Phone Guard ({host})",
                        data={CONF_ADDRESS: address, CONF_ACCESS_KEY: user_input[CONF_ACCESS_KEY]},
                    )
                errors["base"] = error

        return self.async_show_form(
            step_id="user", data_schema=USER_SCHEMA, errors=errors
        )

    async def async_step_reauth(self, entry_data: dict[str, Any]) -> ConfigFlowResult:
        """Called when the companion rejects the stored key."""
        return await self.async_step_reauth_confirm()

    async def async_step_reauth_confirm(
        self, user_input: dict[str, Any] | None = None
    ) -> ConfigFlowResult:
        entry = self._get_reauth_entry()
        errors: dict[str, str] = {}
        if user_input is not None:
            error = await self._async_check(entry.data[CONF_ADDRESS], user_input[CONF_ACCESS_KEY])
            if error is None:
                return self.async_update_reload_and_abort(
                    entry, data_updates={CONF_ACCESS_KEY: user_input[CONF_ACCESS_KEY]}
                )
            errors["base"] = error

        return self.async_show_form(
            step_id="reauth_confirm",
            data_schema=REAUTH_SCHEMA,
            errors=errors,
            description_placeholders={"address": entry.data[CONF_ADDRESS]},
        )

    async def _async_check(self, address: str, access_key: str) -> str | None:
        """Read the state once. Return an error key, or None when the key works."""
        client = PhoneGuardClient(async_get_clientsession(self.hass), address, access_key)
        try:
            await client.get_state()
        except InvalidAddressError:
            return "invalid_address"
        except AuthError:
            return "invalid_auth"
        except CannotConnectError:
            return "cannot_connect"
        except PhoneGuardError:
            return "unknown"
        return None
