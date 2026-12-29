"""Event entity for HomeSleep wakeup lifecycle actions."""
from __future__ import annotations

from typing import Any

from homeassistant.components.event import EventEntity
from homeassistant.core import HomeAssistant, callback
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from . import HomeSleepConfigEntry, HomeSleepRuntimeData
from .const import LIFECYCLE_EVENTS
from .entity import HomeSleepEntity


async def async_setup_entry(
    hass: HomeAssistant,
    entry: HomeSleepConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Set up the HomeSleep wakeup event entity."""
    async_add_entities([HomeSleepWakeupEventEntity(entry.runtime_data)])


class HomeSleepWakeupEventEntity(HomeSleepEntity, EventEntity):
    """Fires discrete lifecycle events for the wakeup alarm."""

    _attr_translation_key = "wakeup"
    _attr_event_types = list(LIFECYCLE_EVENTS)
    _attr_icon = "mdi:bell-ring-outline"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
        super().__init__(runtime_data, "wakeup")

    @callback
    def _handle_update(self, event_name: str | None) -> None:
        """Emit an HA event only when a discrete wakeup lifecycle event arrives."""
        if event_name not in LIFECYCLE_EVENTS:
            return

        state = self._state
        event_data: dict[str, Any] = {
            "wakeup_time": state.wakeup_time,
            "bedtime": state.bedtime,
            "next_wakeup": state.next_wakeup.isoformat() if state.next_wakeup else None,
            "snoozed_until": state.snoozed_until.isoformat() if state.snoozed_until else None,
        }
        self._trigger_event(event_name, event_data)
        self.async_write_ha_state()
