"""Unit tests for the NightArc Home Assistant custom integration."""
from __future__ import annotations

import asyncio
from datetime import datetime, timedelta, timezone
import importlib
import json
from pathlib import Path
import sys
import types
import unittest

REPO_ROOT = Path(__file__).resolve().parent.parent
INTEGRATION_DIR = REPO_ROOT / "custom_components" / "nightarc"

if str(REPO_ROOT) not in sys.path:
    sys.path.insert(0, str(REPO_ROOT))


def _install_ha_stubs() -> None:
    """Install minimal Home Assistant module stubs so integration modules can be tested standalone."""
    if "homeassistant" in sys.modules:
        return

    ha = types.ModuleType("homeassistant")
    components = types.ModuleType("homeassistant.components")
    sensor_mod = types.ModuleType("homeassistant.components.sensor")
    binary_sensor_mod = types.ModuleType("homeassistant.components.binary_sensor")
    event_mod = types.ModuleType("homeassistant.components.event")
    webhook_mod = types.ModuleType("homeassistant.components.webhook")
    config_entries_mod = types.ModuleType("homeassistant.config_entries")
    const_mod = types.ModuleType("homeassistant.const")
    core_mod = types.ModuleType("homeassistant.core")
    helpers_mod = types.ModuleType("homeassistant.helpers")
    device_registry_mod = types.ModuleType("homeassistant.helpers.device_registry")
    dispatcher_mod = types.ModuleType("homeassistant.helpers.dispatcher")
    entity_mod = types.ModuleType("homeassistant.helpers.entity")
    entity_platform_mod = types.ModuleType("homeassistant.helpers.entity_platform")
    storage_mod = types.ModuleType("homeassistant.helpers.storage")

    class SensorDeviceClass:
        TIMESTAMP = "timestamp"
        ENUM = "enum"
        DURATION = "duration"

    class SensorEntity:
        pass

    class BinarySensorEntity:
        pass

    class EventEntity:
        def __init__(self) -> None:
            self.triggered_events: list[tuple[str, dict]] = []

        def _trigger_event(self, event_type: str, event_data: dict | None = None) -> None:
            if not hasattr(self, "triggered_events"):
                self.triggered_events = []
            self.triggered_events.append((event_type, event_data or {}))

    class Entity:
        def __init__(self) -> None:
            self.write_count = 0

        def async_write_ha_state(self) -> None:
            self.write_count = getattr(self, "write_count", 0) + 1

        def async_on_remove(self, func):
            return func

    class DeviceInfo(dict):
        pass

    class Platform:
        SENSOR = "sensor"
        BINARY_SENSOR = "binary_sensor"
        EVENT = "event"

    class UnitOfTime:
        MINUTES = "min"

    class ConfigEntry:
        def __class_getitem__(cls, item):
            return cls

    class ConfigFlow:
        def __init_subclass__(cls, **kwargs):
            pass

        def async_show_form(self, **kwargs):
            return {"type": "form", **kwargs}

        def async_create_entry(self, **kwargs):
            return {"type": "create_entry", **kwargs}

    class OptionsFlow:
        def async_show_form(self, **kwargs):
            return {"type": "form", **kwargs}

        def async_create_entry(self, **kwargs):
            return {"type": "create_entry", **kwargs}

    class HomeAssistant:
        pass

    class Store:
        def __init__(self, hass, version, key):
            self.data = None

        async def async_load(self):
            return self.data

        async def async_save(self, data):
            self.data = data

        async def async_remove(self):
            self.data = None

    sensor_mod.SensorDeviceClass = SensorDeviceClass
    sensor_mod.SensorEntity = SensorEntity
    binary_sensor_mod.BinarySensorEntity = BinarySensorEntity
    event_mod.EventEntity = EventEntity
    webhook_mod.async_register = lambda *a, **kw: None
    webhook_mod.async_unregister = lambda *a, **kw: None
    webhook_mod.async_generate_id = lambda: "stub-webhook-id"
    webhook_mod.async_generate_url = lambda hass, wh_id: f"https://ha.local/api/webhook/{wh_id}"
    config_entries_mod.ConfigEntry = ConfigEntry
    config_entries_mod.ConfigFlow = ConfigFlow
    config_entries_mod.OptionsFlow = OptionsFlow
    config_entries_mod.ConfigFlowResult = dict
    const_mod.Platform = Platform
    const_mod.UnitOfTime = UnitOfTime
    core_mod.HomeAssistant = HomeAssistant
    core_mod.callback = lambda fn: fn
    device_registry_mod.DeviceInfo = DeviceInfo
    dispatcher_mod.async_dispatcher_connect = lambda hass, signal, target: (lambda: None)
    dispatcher_mod.async_dispatcher_send = lambda hass, signal, *args: None
    entity_mod.Entity = Entity
    entity_platform_mod.AddEntitiesCallback = object
    storage_mod.Store = Store

    aiohttp_mod = types.ModuleType("aiohttp")
    aiohttp_web_mod = types.ModuleType("aiohttp.web")
    aiohttp_web_mod.Request = object
    aiohttp_web_mod.Response = object
    aiohttp_web_mod.json_response = lambda data, status=200: {"data": data, "status": status}
    aiohttp_mod.web = aiohttp_web_mod

    vol_mod = types.ModuleType("voluptuous")
    vol_mod.Schema = lambda x: x
    vol_mod.Required = lambda k, default=None: k
    vol_mod.Optional = lambda k, default=None: k

    for name, mod in [
        ("aiohttp", aiohttp_mod),
        ("aiohttp.web", aiohttp_web_mod),
        ("voluptuous", vol_mod),
        ("homeassistant", ha),
        ("homeassistant.components", components),
        ("homeassistant.components.sensor", sensor_mod),
        ("homeassistant.components.binary_sensor", binary_sensor_mod),
        ("homeassistant.components.event", event_mod),
        ("homeassistant.components.webhook", webhook_mod),
        ("homeassistant.config_entries", config_entries_mod),
        ("homeassistant.const", const_mod),
        ("homeassistant.core", core_mod),
        ("homeassistant.helpers", helpers_mod),
        ("homeassistant.helpers.device_registry", device_registry_mod),
        ("homeassistant.helpers.dispatcher", dispatcher_mod),
        ("homeassistant.helpers.entity", entity_mod),
        ("homeassistant.helpers.entity_platform", entity_platform_mod),
        ("homeassistant.helpers.storage", storage_mod),
    ]:
        sys.modules[name] = mod

    components.webhook = webhook_mod


_install_ha_stubs()

const = importlib.import_module("custom_components.nightarc.const")
store_mod = importlib.import_module("custom_components.nightarc.store")
init_mod = importlib.import_module("custom_components.nightarc")
config_flow_mod = importlib.import_module("custom_components.nightarc.config_flow")
sensor_mod = importlib.import_module("custom_components.nightarc.sensor")
binary_sensor_mod = importlib.import_module("custom_components.nightarc.binary_sensor")
event_mod = importlib.import_module("custom_components.nightarc.event")


class TestMetadataFiles(unittest.TestCase):
    """Validate HACS and HA integration metadata files."""

    def test_hacs_json(self) -> None:
        hacs = json.loads((REPO_ROOT / "hacs.json").read_text(encoding="utf-8"))
        self.assertEqual(hacs["name"], "NightArc")
        self.assertFalse(hacs["content_in_root"])

    def test_manifest_json(self) -> None:
        manifest = json.loads((INTEGRATION_DIR / "manifest.json").read_text(encoding="utf-8"))
        self.assertEqual(manifest["domain"], "nightarc")
        self.assertTrue(manifest["config_flow"])
        self.assertIn("webhook", manifest["dependencies"])
        self.assertEqual(manifest["iot_class"], "local_push")

    def test_strings_and_translations_match(self) -> None:
        strings = json.loads((INTEGRATION_DIR / "strings.json").read_text(encoding="utf-8"))
        en = json.loads((INTEGRATION_DIR / "translations" / "en.json").read_text(encoding="utf-8"))
        self.assertEqual(strings, en)

    def test_brand_icons_exist(self) -> None:
        self.assertTrue((INTEGRATION_DIR / "brand" / "icon.png").is_file())
        self.assertTrue((INTEGRATION_DIR / "brand" / "icon@2x.png").is_file())
        self.assertTrue((INTEGRATION_DIR / "brand" / "logo.png").is_file())
        self.assertTrue((INTEGRATION_DIR / "brand" / "logo@2x.png").is_file())
        self.assertTrue((INTEGRATION_DIR / "brand" / "dark_logo.png").is_file())
        self.assertTrue((INTEGRATION_DIR / "brand" / "dark_logo@2x.png").is_file())


class TestPayloadParsingAndRestore(unittest.TestCase):
    """Validate payload parsing, error handling, and HA restart normalization."""

    def _valid_payload(self, **overrides) -> dict:
        base = {
            "schema_version": 1,
            "device_id": "11111111-2222-3333-4444-555555555555",
            "device_name": "Pixel 9",
            "app_version": "0.1.0",
            "event": "schedule_changed",
            "timestamp": "2026-12-29T22:15:00+01:00",
            "enabled": True,
            "state": "scheduled",
            "bedtime": "23:00",
            "wakeup_time": "07:00",
            "sleep_duration_minutes": 480,
            "next_wakeup": "2026-12-30T07:00:00+01:00",
            "snoozed_until": None,
            "snooze_duration_minutes": 10,
        }
        base.update(overrides)
        return base

    def test_valid_scheduled_payload(self) -> None:
        state, event = store_mod.parse_payload(self._valid_payload())
        self.assertTrue(state.enabled)
        self.assertEqual(state.state, const.STATE_SCHEDULED)
        self.assertEqual(state.bedtime, "23:00")
        self.assertEqual(state.wakeup_time, "07:00")
        self.assertEqual(state.sleep_duration_minutes, 480)
        self.assertEqual(state.next_wakeup, datetime(2026, 12, 30, 7, 0, tzinfo=timezone(timedelta(hours=1))))
        self.assertEqual(event, "schedule_changed")

    def test_disabled_clears_next_wakeup_and_snoozed_until(self) -> None:
        state, _ = store_mod.parse_payload(
            self._valid_payload(
                enabled=False,
                state="disabled",
                next_wakeup="2026-12-30T07:00:00+01:00",
                snoozed_until="2026-12-30T07:10:00+01:00",
            )
        )
        self.assertFalse(state.enabled)
        self.assertIsNone(state.next_wakeup)
        self.assertIsNone(state.snoozed_until)

    def test_rejects_invalid_payloads(self) -> None:
        with self.assertRaises(ValueError):
            store_mod.parse_payload(["not", "a", "dict"])
        with self.assertRaises(ValueError):
            store_mod.parse_payload(self._valid_payload(enabled="yes"))
        with self.assertRaises(ValueError):
            store_mod.parse_payload(self._valid_payload(state="unknown_state"))
        with self.assertRaises(ValueError):
            store_mod.parse_payload(self._valid_payload(wakeup_time="25:99"))
        with self.assertRaises(ValueError):
            store_mod.parse_payload(self._valid_payload(next_wakeup="not-a-date"))
        with self.assertRaises(ValueError):
            store_mod.parse_payload(self._valid_payload(sleep_duration_minutes=True))

    def test_storage_round_trip(self) -> None:
        original, _ = store_mod.parse_payload(self._valid_payload())
        restored = store_mod.NightArcState.from_storage_dict(original.to_storage_dict())
        self.assertEqual(restored, original)

    def test_restore_downgrades_stale_ringing_and_expired_snooze(self) -> None:
        now = datetime(2026, 12, 30, 8, 0, tzinfo=timezone.utc)

        ringing_state, _ = store_mod.parse_payload(self._valid_payload(state="ringing"))
        normalized_ringing = store_mod.normalize_restored_state(ringing_state, now=now)
        self.assertEqual(normalized_ringing.state, const.STATE_SCHEDULED)

        expired_snooze, _ = store_mod.parse_payload(
            self._valid_payload(state="snoozed", snoozed_until="2026-12-30T07:30:00+00:00")
        )
        normalized_expired = store_mod.normalize_restored_state(expired_snooze, now=now)
        self.assertEqual(normalized_expired.state, const.STATE_SCHEDULED)
        self.assertIsNone(normalized_expired.snoozed_until)

        future_snooze, _ = store_mod.parse_payload(
            self._valid_payload(state="snoozed", snoozed_until="2026-12-30T08:10:00+00:00")
        )
        normalized_future = store_mod.normalize_restored_state(future_snooze, now=now)
        self.assertEqual(normalized_future.state, const.STATE_SNOOZED)
        self.assertIsNotNone(normalized_future.snoozed_until)


class TestEntities(unittest.TestCase):
    """Validate sensor, binary sensor, and event entity behavior."""

    def _make_runtime(self):
        store = store_mod.NightArcStore(None, "entry_1")
        return init_mod.NightArcRuntimeData(
            entry_id="entry_1",
            device_name="Pixel 9",
            webhook_id="wh_1",
            store=store,
        )

    def test_entities_before_and_after_sync(self) -> None:
        runtime = self._make_runtime()
        next_wakeup = sensor_mod.NightArcNextWakeupSensor(runtime)
        state_sensor = sensor_mod.NightArcStateSensor(runtime)
        wakeup_time = sensor_mod.NightArcWakeupTimeSensor(runtime)
        bedtime = sensor_mod.NightArcBedtimeSensor(runtime)
        duration = sensor_mod.NightArcDurationSensor(runtime)
        ringing = binary_sensor_mod.NightArcRingingBinarySensor(runtime)
        snoozed = binary_sensor_mod.NightArcSnoozedBinarySensor(runtime)
        enabled = binary_sensor_mod.NightArcEnabledBinarySensor(runtime)
        wakeup_event = event_mod.NightArcWakeupEventEntity(runtime)

        # Before first sync, values are unknown (None)
        self.assertIsNone(next_wakeup.native_value)
        self.assertIsNone(state_sensor.native_value)
        self.assertIsNone(ringing.is_on)

        # Apply a ringing payload
        parsed, ev = store_mod.parse_payload(
            {
                "schema_version": 1,
                "device_id": "abc",
                "device_name": "Pixel 9",
                "app_version": "0.1.0",
                "event": "ringing",
                "timestamp": "2026-12-30T07:00:00+01:00",
                "enabled": True,
                "state": "ringing",
                "bedtime": "23:00",
                "wakeup_time": "07:00",
                "sleep_duration_minutes": 480,
                "next_wakeup": "2026-12-30T07:00:00+01:00",
                "snoozed_until": None,
                "snooze_duration_minutes": 10,
            }
        )
        runtime.store.state = parsed
        runtime.store.has_data = True

        self.assertEqual(state_sensor.native_value, "ringing")
        self.assertEqual(wakeup_time.native_value, "07:00")
        self.assertEqual(bedtime.native_value, "23:00")
        self.assertEqual(duration.native_value, 480)
        self.assertTrue(ringing.is_on)
        self.assertFalse(snoozed.is_on)
        self.assertTrue(enabled.is_on)

        # Event entity fires for lifecycle events, ignores schedule_changed / test
        wakeup_event._handle_update("schedule_changed")
        wakeup_event._handle_update("test")
        self.assertEqual(getattr(wakeup_event, "triggered_events", []), [])

        wakeup_event._handle_update(ev)
        self.assertEqual(len(wakeup_event.triggered_events), 1)
        self.assertEqual(wakeup_event.triggered_events[0][0], "ringing")


class TestConfigAndOptionsFlow(unittest.TestCase):
    """Validate that config and options flows expose only the API key."""

    def test_config_flow_shows_api_key_only(self) -> None:
        flow = config_flow_mod.NightArcConfigFlow()
        result = asyncio.run(
            flow.async_step_user({"device_name": "S25", "local_only": False})
        )
        self.assertEqual(result["type"], "form")
        self.assertEqual(result["step_id"], "webhook")
        placeholders = result["description_placeholders"]
        self.assertEqual(placeholders["device_name"], "S25")
        self.assertEqual(placeholders["api_key"], "stub-webhook-id")
        self.assertNotIn("webhook_url", placeholders)

        created = asyncio.run(flow.async_step_webhook({}))
        self.assertEqual(created["type"], "create_entry")
        self.assertEqual(created["title"], "S25")
        self.assertEqual(created["data"][const.CONF_WEBHOOK_ID], "stub-webhook-id")
        self.assertFalse(created["data"][const.CONF_CLOUDHOOK])

    def test_options_flow_shows_api_key_and_rotates(self) -> None:
        updated_data: dict = {}
        reloaded: list[str] = []

        class FakeConfigEntries:
            def async_update_entry(self, entry, *, data):
                updated_data.update(data)

            async def async_reload(self, entry_id):
                reloaded.append(entry_id)

        class FakeHass:
            config_entries = FakeConfigEntries()

        entry = types.SimpleNamespace(
            entry_id="entry_1",
            title="S25",
            data={
                const.CONF_DEVICE_NAME: "S25",
                const.CONF_WEBHOOK_ID: "initial-key",
                const.CONF_LOCAL_ONLY: False,
                const.CONF_CLOUDHOOK: False,
            },
        )
        flow = config_flow_mod.NightArcOptionsFlow()
        flow.config_entry = entry
        flow.hass = FakeHass()

        shown = asyncio.run(flow.async_step_init())
        self.assertEqual(shown["type"], "form")
        self.assertEqual(shown["description_placeholders"]["api_key"], "initial-key")
        self.assertNotIn("webhook_url", shown["description_placeholders"])

        saved = asyncio.run(
            flow.async_step_init({"local_only": True, "regenerate_api_key": True})
        )
        self.assertEqual(saved["type"], "create_entry")
        self.assertEqual(updated_data[const.CONF_WEBHOOK_ID], "stub-webhook-id")
        self.assertTrue(updated_data[const.CONF_LOCAL_ONLY])
        self.assertEqual(reloaded, ["entry_1"])


if __name__ == "__main__":
    unittest.main()
