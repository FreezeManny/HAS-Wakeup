"""Binary sensor entities for NightArc."""
from __future__ import annotations

from typing import Any

from homeassistant.components.binary_sensor import BinarySensorEntity
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from . import NightArcConfigEntry, NightArcRuntimeData
from .const import STATE_RINGING, STATE_SNOOZED
from .entity import NightArcEntity


async def async_setup_entry(
    hass: HomeAssistant,
    entry: NightArcConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Set up NightArc binary sensor entities."""
    runtime_data = entry.runtime_data
    async_add_entities(
        [
            NightArcRingingBinarySensor(runtime_data),
            NightArcSnoozedBinarySensor(runtime_data),
            NightArcEnabledBinarySensor(runtime_data),
        ]
    )


class NightArcRingingBinarySensor(NightArcEntity, BinarySensorEntity):
    """Indicates whether the wakeup alarm is actively ringing."""

    _attr_translation_key = "ringing"
    _attr_icon = "mdi:alarm-bell"

    def __init__(self, runtime_data: NightArcRuntimeData) -> None:
        super().__init__(runtime_data, "ringing")

    @property
    def is_on(self) -> bool | None:
        if not self._has_data:
            return None
        return self._state.state == STATE_RINGING


class NightArcSnoozedBinarySensor(NightArcEntity, BinarySensorEntity):
    """Indicates whether the wakeup alarm is currently snoozed."""

    _attr_translation_key = "snoozed"
    _attr_icon = "mdi:alarm-snooze"

    def __init__(self, runtime_data: NightArcRuntimeData) -> None:
        super().__init__(runtime_data, "snoozed")

    @property
    def is_on(self) -> bool | None:
        if not self._has_data:
            return None
        return self._state.state == STATE_SNOOZED

    @property
    def extra_state_attributes(self) -> dict[str, Any]:
        snoozed_until = self._state.snoozed_until
        return {
            "snoozed_until": snoozed_until.isoformat() if snoozed_until else None,
        }


class NightArcEnabledBinarySensor(NightArcEntity, BinarySensorEntity):
    """Indicates whether the daily wakeup schedule is turned on."""

    _attr_translation_key = "enabled"
    _attr_icon = "mdi:alarm-check"

    def __init__(self, runtime_data: NightArcRuntimeData) -> None:
        super().__init__(runtime_data, "enabled")

    @property
    def is_on(self) -> bool | None:
        if not self._has_data:
            return None
        return self._state.enabled
