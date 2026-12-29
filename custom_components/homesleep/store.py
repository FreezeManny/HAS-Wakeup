"""State model, payload validation, and persistent storage for HomeSleep."""
from __future__ import annotations

from dataclasses import dataclass
from datetime import datetime, timezone
import re
from typing import Any

from .const import (
    STATE_DISABLED,
    STATE_RINGING,
    STATE_SCHEDULED,
    STATE_SNOOZED,
    STORAGE_VERSION,
    VALID_STATES,
)

_HHMM_RE = re.compile(r"^([01]\d|2[0-3]):([0-5]\d)$")


def _parse_iso_datetime(value: Any, field_name: str) -> datetime | None:
    """Parse an optional ISO-8601 datetime string into an aware datetime."""
    if value is None or value == "":
        return None
    if not isinstance(value, str):
        raise ValueError(f"{field_name} must be an ISO-8601 string or null")
    normalized = value.strip()
    if normalized.endswith("Z"):
        normalized = normalized[:-1] + "+00:00"
    try:
        dt = datetime.fromisoformat(normalized)
    except ValueError as err:
        raise ValueError(f"Invalid ISO-8601 datetime for {field_name}: {value!r}") from err
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=timezone.utc)
    return dt


def _parse_hhmm(value: Any, field_name: str) -> str | None:
    """Validate an optional HH:MM 24-hour time string."""
    if value is None or value == "":
        return None
    if not isinstance(value, str) or not _HHMM_RE.match(value):
        raise ValueError(f"{field_name} must be HH:MM (24-hour) or null")
    return value


def _parse_optional_non_negative_int(value: Any, field_name: str) -> int | None:
    """Validate an optional non-negative integer (rejecting booleans)."""
    if value is None:
        return None
    if isinstance(value, bool) or not isinstance(value, int) or value < 0:
        raise ValueError(f"{field_name} must be a non-negative integer or null")
    return value


def _parse_optional_str(value: Any, field_name: str, max_len: int = 128) -> str | None:
    """Validate an optional string with a length bound."""
    if value is None or value == "":
        return None
    if not isinstance(value, str):
        raise ValueError(f"{field_name} must be a string or null")
    trimmed = value.strip()
    if not trimmed:
        return None
    return trimmed[:max_len]


@dataclass
class HomeSleepState:
    """In-memory and persisted state for a single HomeSleep phone."""

    enabled: bool = False
    state: str = STATE_DISABLED
    bedtime: str | None = None
    wakeup_time: str | None = None
    sleep_duration_minutes: int | None = None
    next_wakeup: datetime | None = None
    snoozed_until: datetime | None = None
    snooze_duration_minutes: int | None = None
    last_event: str | None = None
    last_sync: datetime | None = None
    device_id: str | None = None
    device_name: str | None = None
    app_version: str | None = None

    def to_storage_dict(self) -> dict[str, Any]:
        """Serialize state into JSON-safe storage format."""
        return {
            "enabled": self.enabled,
            "state": self.state,
            "bedtime": self.bedtime,
            "wakeup_time": self.wakeup_time,
            "sleep_duration_minutes": self.sleep_duration_minutes,
            "next_wakeup": self.next_wakeup.isoformat() if self.next_wakeup else None,
            "snoozed_until": self.snoozed_until.isoformat() if self.snoozed_until else None,
            "snooze_duration_minutes": self.snooze_duration_minutes,
            "last_event": self.last_event,
            "last_sync": self.last_sync.isoformat() if self.last_sync else None,
            "device_id": self.device_id,
            "device_name": self.device_name,
            "app_version": self.app_version,
        }

    @classmethod
    def from_storage_dict(cls, data: dict[str, Any]) -> HomeSleepState:
        """Restore state from persisted HA storage."""
        raw_state = data.get("state", STATE_DISABLED)
        if raw_state not in VALID_STATES:
            raw_state = STATE_DISABLED
        return cls(
            enabled=bool(data.get("enabled", False)),
            state=raw_state,
            bedtime=_parse_hhmm(data.get("bedtime"), "bedtime"),
            wakeup_time=_parse_hhmm(data.get("wakeup_time"), "wakeup_time"),
            sleep_duration_minutes=_parse_optional_non_negative_int(
                data.get("sleep_duration_minutes"), "sleep_duration_minutes"
            ),
            next_wakeup=_parse_iso_datetime(data.get("next_wakeup"), "next_wakeup"),
            snoozed_until=_parse_iso_datetime(data.get("snoozed_until"), "snoozed_until"),
            snooze_duration_minutes=_parse_optional_non_negative_int(
                data.get("snooze_duration_minutes"), "snooze_duration_minutes"
            ),
            last_event=_parse_optional_str(data.get("last_event"), "last_event"),
            last_sync=_parse_iso_datetime(data.get("last_sync"), "last_sync"),
            device_id=_parse_optional_str(data.get("device_id"), "device_id"),
            device_name=_parse_optional_str(data.get("device_name"), "device_name"),
            app_version=_parse_optional_str(data.get("app_version"), "app_version"),
        )


def parse_payload(
    payload: Any,
    *,
    now: datetime | None = None,
) -> tuple[HomeSleepState, str | None]:
    """Validate and parse a HomeSleep webhook JSON payload.

    Returns ``(new_state, event_name)``. Raises ``ValueError`` on invalid input.
    """
    if not isinstance(payload, dict):
        raise ValueError("Payload must be a JSON object")

    schema_version = payload.get("schema_version", 1)
    if isinstance(schema_version, bool) or not isinstance(schema_version, int) or schema_version < 1:
        raise ValueError("schema_version must be a positive integer")

    enabled = payload.get("enabled")
    if not isinstance(enabled, bool):
        raise ValueError("enabled must be a boolean")

    state = payload.get("state")
    if not isinstance(state, str) or state not in VALID_STATES:
        raise ValueError(f"state must be one of {VALID_STATES}")

    bedtime = _parse_hhmm(payload.get("bedtime"), "bedtime")
    wakeup_time = _parse_hhmm(payload.get("wakeup_time"), "wakeup_time")
    sleep_duration = _parse_optional_non_negative_int(
        payload.get("sleep_duration_minutes"), "sleep_duration_minutes"
    )
    snooze_duration = _parse_optional_non_negative_int(
        payload.get("snooze_duration_minutes"), "snooze_duration_minutes"
    )
    next_wakeup = _parse_iso_datetime(payload.get("next_wakeup"), "next_wakeup")
    snoozed_until = _parse_iso_datetime(payload.get("snoozed_until"), "snoozed_until")
    timestamp = _parse_iso_datetime(payload.get("timestamp"), "timestamp")
    event_name = _parse_optional_str(payload.get("event"), "event", max_len=64)

    if not enabled:
        next_wakeup = None
        snoozed_until = None

    sync_time = timestamp or now or datetime.now(timezone.utc)

    parsed = HomeSleepState(
        enabled=enabled,
        state=state,
        bedtime=bedtime,
        wakeup_time=wakeup_time,
        sleep_duration_minutes=sleep_duration,
        next_wakeup=next_wakeup,
        snoozed_until=snoozed_until,
        snooze_duration_minutes=snooze_duration,
        last_event=event_name,
        last_sync=sync_time,
        device_id=_parse_optional_str(payload.get("device_id"), "device_id"),
        device_name=_parse_optional_str(payload.get("device_name"), "device_name"),
        app_version=_parse_optional_str(payload.get("app_version"), "app_version"),
    )
    return parsed, event_name


def normalize_restored_state(
    state: HomeSleepState,
    *,
    now: datetime | None = None,
) -> HomeSleepState:
    """Sanitize state loaded from disk after an HA restart.

    Prevents transient states (like ``ringing`` or an expired ``snoozed``) from
    staying stuck active indefinitely across a Home Assistant reboot.
    """
    current_time = now or datetime.now(timezone.utc)

    if state.state == STATE_RINGING:
        state.state = STATE_SCHEDULED if state.enabled else STATE_DISABLED

    if state.state == STATE_SNOOZED:
        if state.snoozed_until is None or state.snoozed_until <= current_time:
            state.state = STATE_SCHEDULED if state.enabled else STATE_DISABLED
            state.snoozed_until = None

    if not state.enabled:
        state.state = STATE_DISABLED
        state.next_wakeup = None
        state.snoozed_until = None

    return state


class HomeSleepStore:
    """Manages state and HA storage persistence for a single HomeSleep entry."""

    def __init__(self, hass: Any, entry_id: str) -> None:
        from homeassistant.helpers.storage import Store

        self._store: Store[dict[str, Any]] = Store(
            hass, STORAGE_VERSION, f"homesleep.{entry_id}"
        )
        self.state: HomeSleepState = HomeSleepState()
        self.has_data: bool = False

    async def async_load(self) -> None:
        """Restore persisted state from HA storage if present."""
        raw = await self._store.async_load()
        if not isinstance(raw, dict):
            return
        try:
            restored = HomeSleepState.from_storage_dict(raw)
        except ValueError:
            return
        self.state = normalize_restored_state(restored)
        self.has_data = True

    async def async_apply_payload(self, payload: Any) -> str | None:
        """Validate, apply, and persist an incoming webhook payload."""
        new_state, event_name = parse_payload(payload)
        self.state = new_state
        self.has_data = True
        await self._store.async_save(self.state.to_storage_dict())
        return event_name

    async def async_remove(self) -> None:
        """Remove persisted storage when the config entry is deleted."""
        await self._store.async_remove()
