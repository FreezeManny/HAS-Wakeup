"""Base entity for HomeSleep."""
from __future__ import annotations

from homeassistant.core import callback
from homeassistant.helpers.device_registry import DeviceInfo
from homeassistant.helpers.dispatcher import async_dispatcher_connect
from homeassistant.helpers.entity import Entity

from . import HomeSleepRuntimeData
from .const import DOMAIN, signal_update
from .store import HomeSleepState


class HomeSleepEntity(Entity):
    """Shared base entity for all HomeSleep platforms."""

    _attr_has_entity_name = True
    _attr_should_poll = False

    def __init__(self, runtime_data: HomeSleepRuntimeData, key: str) -> None:
        self._runtime_data = runtime_data
        self._attr_unique_id = f"{runtime_data.entry_id}_{key}"

    @property
    def _state(self) -> HomeSleepState:
        return self._runtime_data.store.state

    @property
    def _has_data(self) -> bool:
        return self._runtime_data.store.has_data

    @property
    def device_info(self) -> DeviceInfo:
        """Return device information for this phone."""
        state = self._state
        info = DeviceInfo(
            identifiers={(DOMAIN, self._runtime_data.entry_id)},
            name=self._runtime_data.device_name,
            manufacturer="HomeSleep",
            model=state.device_name or "Android",
        )
        if state.app_version:
            info["sw_version"] = state.app_version
        return info

    async def async_added_to_hass(self) -> None:
        """Subscribe to webhook updates."""
        self.async_on_remove(
            async_dispatcher_connect(
                self.hass,
                signal_update(self._runtime_data.entry_id),
                self._handle_update,
            )
        )

    @callback
    def _handle_update(self, event_name: str | None) -> None:
        """Handle updated state pushed by the Android app."""
        self.async_write_ha_state()
