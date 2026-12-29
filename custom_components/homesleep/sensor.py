"""Sensor entities for HomeSleep."""
from __future__ import annotations

from datetime import datetime
from typing import Any

from homeassistant.components.sensor import SensorDeviceClass, SensorEntity
from homeassistant.const import UnitOfTime
from homeassistant.core import HomeAssistant
from homeassistant.helpers.entity_platform import AddEntitiesCallback

from . import HomeSleepConfigEntry, HomeSleepRuntimeData
from .const import VALID_STATES
from .entity import HomeSleepEntity


async def async_setup_entry(
    hass: HomeAssistant,
    entry: HomeSleepConfigEntry,
    async_add_entities: AddEntitiesCallback,
) -> None:
    """Set up HomeSleep sensor entities."""
    runtime_data = entry.runtime_data
    async_add_entities(
        [
            HomeSleepNextWakeupSensor(runtime_data),
            HomeSleepStateSensor(runtime_data),
            HomeSleepWakeupTimeSensor(runtime_data),
            HomeSleepBedtimeSensor(runtime_data),
            HomeSleepDurationSensor(runtime_data),
        ]
    )


class HomeSleepNextWakeupSensor(HomeSleepEntity, SensorEntity):
    """Timestamp of the next scheduled wakeup alarm."""

    _attr_translation_key = "next_wakeup"
    _attr_device_class = SensorDeviceClass.TIMESTAMP
    _attr_icon = "mdi:alarm"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
        super().__init__(runtime_data, "next_wakeup")

    @property
    def native_value(self) -> datetime | None:
        if not self._has_data or not self._state.enabled:
            return None
        return self._state.next_wakeup

    @property
    def extra_state_attributes(self) -> dict[str, Any]:
        state = self._state
        return {
            "wakeup_time": state.wakeup_time,
            "bedtime": state.bedtime,
            "state": state.state,
            "snooze_duration_minutes": state.snooze_duration_minutes,
        }


class HomeSleepStateSensor(HomeSleepEntity, SensorEntity):
    """Current alarm lifecycle state."""

    _attr_translation_key = "state"
    _attr_device_class = SensorDeviceClass.ENUM
    _attr_options = list(VALID_STATES)
    _attr_icon = "mdi:sleep"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
        super().__init__(runtime_data, "state")

    @property
    def native_value(self) -> str | None:
        if not self._has_data:
            return None
        return self._state.state

    @property
    def extra_state_attributes(self) -> dict[str, Any]:
        state = self._state
        return {
            "last_event": state.last_event,
            "last_sync": state.last_sync.isoformat() if state.last_sync else None,
        }


class HomeSleepWakeupTimeSensor(HomeSleepEntity, SensorEntity):
    """Configured daily wakeup time (HH:MM)."""

    _attr_translation_key = "wakeup_time"
    _attr_icon = "mdi:weather-sunset-up"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
        super().__init__(runtime_data, "wakeup_time")

    @property
    def native_value(self) -> str | None:
        if not self._has_data:
            return None
        return self._state.wakeup_time


class HomeSleepBedtimeSensor(HomeSleepEntity, SensorEntity):
    """Configured daily bedtime (HH:MM)."""

    _attr_translation_key = "bedtime"
    _attr_icon = "mdi:bed-clock"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
        super().__init__(runtime_data, "bedtime")

    @property
    def native_value(self) -> str | None:
        if not self._has_data:
            return None
        return self._state.bedtime


class HomeSleepDurationSensor(HomeSleepEntity, SensorEntity):
    """Configured sleep duration between bedtime and wakeup time."""

    _attr_translation_key = "sleep_duration"
    _attr_device_class = SensorDeviceClass.DURATION
    _attr_native_unit_of_measurement = UnitOfTime.MINUTES
    _attr_icon = "mdi:timer-sand"

    def __init__(self, runtime_data: HomeSleepRuntimeData) -> None:
        super().__init__(runtime_data, "sleep_duration")

    @property
    def native_value(self) -> int | None:
        if not self._has_data:
            return None
        return self._state.sleep_duration_minutes
