"""Constants for the HomeSleep integration."""
from __future__ import annotations

DOMAIN = "homesleep"
SCHEMA_VERSION = 1

CONF_DEVICE_NAME = "device_name"
CONF_WEBHOOK_ID = "webhook_id"
CONF_LOCAL_ONLY = "local_only"
CONF_CLOUDHOOK = "cloudhook"

STORAGE_VERSION = 1

STATE_DISABLED = "disabled"
STATE_SCHEDULED = "scheduled"
STATE_UPCOMING = "upcoming"
STATE_RINGING = "ringing"
STATE_SNOOZED = "snoozed"
STATE_MISSED = "missed"

VALID_STATES: tuple[str, ...] = (
    STATE_DISABLED,
    STATE_SCHEDULED,
    STATE_UPCOMING,
    STATE_RINGING,
    STATE_SNOOZED,
    STATE_MISSED,
)

EVENT_SCHEDULE_CHANGED = "schedule_changed"
EVENT_UPCOMING = "upcoming"
EVENT_RINGING = "ringing"
EVENT_SNOOZED = "snoozed"
EVENT_SKIPPED = "skipped"
EVENT_DISMISSED = "dismissed"
EVENT_MISSED = "missed"
EVENT_TEST = "test"

LIFECYCLE_EVENTS: tuple[str, ...] = (
    EVENT_UPCOMING,
    EVENT_RINGING,
    EVENT_SNOOZED,
    EVENT_SKIPPED,
    EVENT_DISMISSED,
    EVENT_MISSED,
)


def signal_update(entry_id: str) -> str:
    """Return the dispatcher signal name for a config entry."""
    return f"{DOMAIN}_update_{entry_id}"
