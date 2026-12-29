"""Binary sensor entities for HomeSleep."""
from __future__ import annotations

from typing import Any

from homeassistant.components.binary_sensor import BinarySensorEntity
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from . import HomeSleepConfigEntry, HomeSleepRuntimeData
from .const import STATE_RINGING, STATE_SNOOZED
from .entity import HomeSleepEntity


async def async_setup_entry(
    hass: HomeAssistant,
    entry: HomeSleepConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Set up HomeSleep binary sensor entities."""
    runtime_data = entry.runtime_data
    async_add_entities(
        [
            HomeSleepRingingBinarySensor(runtime_data),
            HomeSleepSnoozedBinarySensor(runtime_data),
            HomeSleepEnabledBinarySensor(runtime_data),
        ]
    )


class HomeSleepRingingBinarySensor(HomeSleepEntity, BinarySensorEntity):
    """Indicates whether the wakeup alarm is actively ringing."""

    _attr_translation_key = "ringing"
    _attr_icon = "mdi:alarm-bell"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
        super().__init__(runtime_data, "ringing")

    @property
    def is_on(self) -> bool | None:
        if not self._has_data:
            return None
        return self._state.state == STATE_RINGING


class HomeSleepSnoozedBinarySensor(HomeSleepEntity, BinarySensorEntity):
    """Indicates whether the wakeup alarm is currently snoozed."""

    _attr_translation_key = "snoozed"
    _attr_icon = "mdi:alarm-snooze"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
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


class HomeSleepEnabledBinarySensor(HomeSleepEntity, BinarySensorEntity):
    """Indicates whether the daily wakeup schedule is turned on."""

    _attr_translation_key = "enabled"
    _attr_icon = "mdi:alarm-check"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
        super().__init__(runtime_data, "enabled")

    @property
    def is_on(self) -> bool | None:
        if not self._has_data:
            return None
        return self._state.enabled
