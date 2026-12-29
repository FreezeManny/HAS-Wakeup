"""Event entity for NightArc wakeup lifecycle actions."""
from __future__ import annotations

from typing import Any

from homeassistant.components.event import EventEntity
from homeassistant.core import HomeAssistant, callback
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from . import NightArcConfigEntry, NightArcRuntimeData
from .const import LIFECYCLE_EVENTS
from .entity import NightArcEntity


async def async_setup_entry(
    hass: HomeAssistant,
    entry: NightArcConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Set up the NightArc wakeup event entity."""
    async_add_entities([NightArcWakeupEventEntity(entry.runtime_data)])


class NightArcWakeupEventEntity(NightArcEntity, EventEntity):
    """Fires discrete lifecycle events for the wakeup alarm."""

    _attr_translation_key = "wakeup"
    _attr_event_types = list(LIFECYCLE_EVENTS)
    _attr_icon = "mdi:bell-ring-outline"

    def __init__(self, runtime_data: NightArcRuntimeData) -> None:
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
