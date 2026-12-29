"""Config and options flows for HomeSleep."""
from __future__ import annotations

import logging
from typing import Any

import voluptuous as vol

from homeassistant import config_entries
from homeassistant.components import webhook
from homeassistant.core import HomeAssistant, callback

from .const import (
    CONF_CLOUDHOOK,
    CONF_DEVICE_NAME,
    CONF_LOCAL_ONLY,
    CONF_WEBHOOK_ID,
    DOMAIN,
)

_LOGGER = logging.getLogger(__name__)


async def _async_get_webhook_url(
    hass: HomeAssistant,
    webhook_id: str,
    local_only: bool,
    existing_cloudhook: str | None = None,
) -> tuple[str, bool]:
    """Build the webhook URL, creating a Nabu Casa cloudhook when appropriate."""
    if not local_only:
        if existing_cloudhook:
            return existing_cloudhook, True
        try:
            from homeassistant.components import cloud

            if cloud.async_active_subscription(hass) and cloud.async_is_logged_in(hass):
                cloudhook_url = await cloud.async_create_cloudhook(hass, webhook_id)
                return cloudhook_url, True
        except Exception:  # noqa: BLE001
            _LOGGER.debug("Cloudhook unavailable; falling back to local/external webhook URL")

    return webhook.async_generate_url(hass, webhook_id), False


async def async_cleanup_cloudhook(hass: HomeAssistant, webhook_id: str, is_cloudhook: bool) -> None:
    """Delete an associated cloudhook if one was created."""
    if not is_cloudhook:
        return
    try:
        from homeassistant.components import cloud

        await cloud.async_delete_cloudhook(hass, webhook_id)
    except Exception:  # noqa: BLE001
        _LOGGER.debug("Unable to delete cloudhook for %s", webhook_id)


class HomeSleepConfigFlow(config_entries.ConfigFlow, domain=DOMAIN):
    """Handle a config flow for HomeSleep."""

    VERSION = 1

    def __init__(self) -> None:
        """Initialize the config flow."""
        self._device_name: str = ""
        self._local_only: bool = False
        self._webhook_id: str = ""
        self._webhook_url: str = ""
        self._is_cloudhook: bool = False

    async def async_step_user(
        self, user_input: dict[str, Any] | None = None
    ) -> config_entries.ConfigFlowResult:
        """Step 1: Ask for phone name and local-only preference."""
        errors: dict[str, str] = {}

        if user_input is not None:
            device_name = str(user_input.get(CONF_DEVICE_NAME, "")).strip()
            if not device_name:
                errors[CONF_DEVICE_NAME] = "empty_device_name"
            else:
                self._device_name = device_name
                self._local_only = bool(user_input.get(CONF_LOCAL_ONLY, False))
                self._webhook_id = webhook.async_generate_id()
                self._webhook_url, self._is_cloudhook = await _async_get_webhook_url(
                    self.hass,
                    self._webhook_id,
                    self._local_only,
                )
                return await self.async_step_webhook()

        schema = vol.Schema(
            {
                vol.Required(CONF_DEVICE_NAME, default="Phone"): str,
                vol.Optional(CONF_LOCAL_ONLY, default=False): bool,
            }
        )
        return self.async_show_form(
            step_id="user",
            data_schema=schema,
            errors=errors,
        )

    async def async_step_webhook(
        self, user_input: dict[str, Any] | None = None
    ) -> config_entries.ConfigFlowResult:
        """Step 2: Display the generated Webhook URL before finishing."""
        if user_input is not None:
            return self.async_create_entry(
                title=self._device_name,
                data={
                    CONF_DEVICE_NAME: self._device_name,
                    CONF_WEBHOOK_ID: self._webhook_id,
                    CONF_LOCAL_ONLY: self._local_only,
                    CONF_CLOUDHOOK: self._is_cloudhook,
                },
            )

        return self.async_show_form(
            step_id="webhook",
            data_schema=vol.Schema({}),
            description_placeholders={
                "device_name": self._device_name,
                "webhook_url": self._webhook_url,
            },
        )

    @staticmethod
    @callback
    def async_get_options_flow(
        config_entry: config_entries.ConfigEntry,
    ) -> HomeSleepOptionsFlow:
        """Return the options flow handler."""
        return HomeSleepOptionsFlow()


class HomeSleepOptionsFlow(config_entries.OptionsFlow):
    """Display the Webhook URL, toggle local-only, or rotate the webhook ID."""

    async def async_step_init(
        self, user_input: dict[str, Any] | None = None
    ) -> config_entries.ConfigFlowResult:
        """Manage HomeSleep entry options."""
        data = dict(self.config_entry.data)
        webhook_id: str = data[CONF_WEBHOOK_ID]
        local_only: bool = bool(data.get(CONF_LOCAL_ONLY, False))
        is_cloudhook: bool = bool(data.get(CONF_CLOUDHOOK, False))

        if user_input is not None:
            new_local_only = bool(user_input.get(CONF_LOCAL_ONLY, local_only))
            regenerate = bool(user_input.get("regenerate_webhook", False))

            if regenerate or new_local_only != local_only:
                if regenerate or new_local_only:
                    await async_cleanup_cloudhook(self.hass, webhook_id, is_cloudhook)
                    is_cloudhook = False
                if regenerate:
                    webhook_id = webhook.async_generate_id()
                _, is_cloudhook = await _async_get_webhook_url(
                    self.hass, webhook_id, new_local_only
                )
                data[CONF_WEBHOOK_ID] = webhook_id
                data[CONF_LOCAL_ONLY] = new_local_only
                data[CONF_CLOUDHOOK] = is_cloudhook
                self.hass.config_entries.async_update_entry(self.config_entry, data=data)
                await self.hass.config_entries.async_reload(self.config_entry.entry_id)

            return self.async_create_entry(title="", data={})

        existing_cloudhook: str | None = None
        if is_cloudhook and not local_only:
            try:
                from homeassistant.components import cloud

                existing_cloudhook = cloud.async_get_cloudhook_url(self.hass, webhook_id)
            except Exception:  # noqa: BLE001
                existing_cloudhook = None

        current_url, _ = await _async_get_webhook_url(
            self.hass,
            webhook_id,
            local_only,
            existing_cloudhook=existing_cloudhook,
        )

        schema = vol.Schema(
            {
                vol.Optional(CONF_LOCAL_ONLY, default=local_only): bool,
                vol.Optional("regenerate_webhook", default=False): bool,
            }
        )
        return self.async_show_form(
            step_id="init",
            data_schema=schema,
            description_placeholders={
                "device_name": data.get(CONF_DEVICE_NAME, self.config_entry.title),
                "webhook_url": current_url,
            },
        )
