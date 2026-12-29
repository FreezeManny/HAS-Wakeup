"""The NightArc integration."""
from __future__ import annotations

from dataclasses import dataclass
import logging
from typing import Any

from aiohttp import web

from homeassistant.components import webhook
from homeassistant.config_entries import ConfigEntry
from homeassistant.const import Platform
from homeassistant.core import HomeAssistant
from homeassistant.helpers.dispatcher import async_dispatcher_send

from .config_flow import async_cleanup_cloudhook
from .const import (
    CONF_CLOUDHOOK,
    CONF_DEVICE_NAME,
    CONF_LOCAL_ONLY,
    CONF_WEBHOOK_ID,
    DOMAIN,
    SCHEMA_VERSION,
    signal_update,
)
from .store import NightArcStore

_LOGGER = logging.getLogger(__name__)

PLATFORMS: list[Platform] = [
    Platform.SENSOR,
    Platform.BINARY_SENSOR,
    Platform.EVENT,
]


@dataclass
class NightArcRuntimeData:
    """Runtime data attached to a NightArc config entry."""

    entry_id: str
    device_name: str
    webhook_id: str
    store: NightArcStore


type NightArcConfigEntry = ConfigEntry[NightArcRuntimeData]


async def async_setup_entry(hass: HomeAssistant, entry: NightArcConfigEntry) -> bool:
    """Set up NightArc from a config entry."""
    device_name: str = entry.data.get(CONF_DEVICE_NAME, entry.title)
    webhook_id: str = entry.data[CONF_WEBHOOK_ID]
    local_only: bool = bool(entry.data.get(CONF_LOCAL_ONLY, False))

    store = NightArcStore(hass, entry.entry_id)
    await store.async_load()

    runtime_data = NightArcRuntimeData(
        entry_id=entry.entry_id,
        device_name=device_name,
        webhook_id=webhook_id,
        store=store,
    )
    entry.runtime_data = runtime_data

    async def handle_webhook(
        hass_instance: HomeAssistant,
        wh_id: str,
        request: web.Request,
    ) -> web.Response:
        """Handle incoming one-way state push from the NightArc Android app."""
        try:
            payload: Any = await request.json()
        except ValueError:
            return web.json_response({"ok": False, "error": "invalid_json"}, status=400)

        try:
            event_name = await store.async_apply_payload(payload)
        except ValueError as err:
            _LOGGER.warning("Rejected NightArc payload for %s: %s", device_name, err)
            return web.json_response({"ok": False, "error": str(err)}, status=400)

        async_dispatcher_send(hass_instance, signal_update(entry.entry_id), event_name)
        return web.json_response({"ok": True, "schema_version": SCHEMA_VERSION})

    webhook.async_register(
        hass,
        DOMAIN,
        f"NightArc ({device_name})",
        webhook_id,
        handle_webhook,
        local_only=local_only,
        allowed_methods=["POST"],
    )

    await hass.config_entries.async_forward_entry_setups(entry, PLATFORMS)
    return True


async def async_unload_entry(hass: HomeAssistant, entry: NightArcConfigEntry) -> bool:
    """Unload a NightArc config entry."""
    webhook.async_unregister(hass, entry.data[CONF_WEBHOOK_ID])
    return await hass.config_entries.async_unload_platforms(entry, PLATFORMS)


async def async_remove_entry(hass: HomeAssistant, entry: NightArcConfigEntry) -> None:
    """Clean up persisted storage and cloudhook when the config entry is removed."""
    store = NightArcStore(hass, entry.entry_id)
    await store.async_remove()
    await async_cleanup_cloudhook(
        hass,
        entry.data[CONF_WEBHOOK_ID],
        bool(entry.data.get(CONF_CLOUDHOOK, False)),
    )
