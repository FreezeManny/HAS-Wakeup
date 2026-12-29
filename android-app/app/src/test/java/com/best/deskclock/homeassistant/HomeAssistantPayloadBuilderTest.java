// SPDX-License-Identifier: GPL-3.0-only

package com.best.deskclock.homeassistant;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.best.deskclock.provider.AlarmInstance;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

public class HomeAssistantPayloadBuilderTest {

    @Test
    public void formatIso8601_handlesPositiveNegativeAndUtcOffsets() {
        Calendar utc = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        utc.clear();
        utc.set(2026, Calendar.DECEMBER, 30, 7, 5, 9);
        assertEquals("2026-12-30T07:05:09+00:00", HomeAssistantPayloadBuilder.formatIso8601(utc));

        Calendar plusOne = Calendar.getInstance(TimeZone.getTimeZone("GMT+01:00"));
        plusOne.clear();
        plusOne.set(2026, Calendar.DECEMBER, 30, 7, 0, 0);
        assertEquals("2026-12-30T07:00:00+01:00", HomeAssistantPayloadBuilder.formatIso8601(plusOne));

        Calendar minusFive = Calendar.getInstance(TimeZone.getTimeZone("GMT-05:00"));
        minusFive.clear();
        minusFive.set(2026, Calendar.DECEMBER, 30, 23, 30, 0);
        assertEquals("2026-12-30T23:30:00-05:00", HomeAssistantPayloadBuilder.formatIso8601(minusFive));
    }

    @Test
    public void resolveState_mapsAllLifecycleStates() {
        assertEquals("disabled", HomeAssistantPayloadBuilder.resolveState(false, AlarmInstance.FIRED_STATE));
        assertEquals("scheduled", HomeAssistantPayloadBuilder.resolveState(true, AlarmInstance.SILENT_STATE));
        assertEquals("upcoming", HomeAssistantPayloadBuilder.resolveState(true, AlarmInstance.NOTIFICATION_STATE));
        assertEquals("ringing", HomeAssistantPayloadBuilder.resolveState(true, AlarmInstance.FIRED_STATE));
        assertEquals("snoozed", HomeAssistantPayloadBuilder.resolveState(true, AlarmInstance.SNOOZE_STATE));
        assertEquals("missed", HomeAssistantPayloadBuilder.resolveState(true, AlarmInstance.MISSED_STATE));
    }

    @Test
    public void buildPayload_enabledAndDisabledSemantics() throws Exception {
        Calendar now = Calendar.getInstance(TimeZone.getTimeZone("GMT+01:00"));
        now.clear();
        now.set(2026, Calendar.DECEMBER, 29, 22, 15, 0);

        Calendar next = Calendar.getInstance(TimeZone.getTimeZone("GMT+01:00"));
        next.clear();
        next.set(2026, Calendar.DECEMBER, 30, 7, 0, 0);

        JSONObject enabledJson = HomeAssistantPayloadBuilder.buildPayload(
            true,
            HomeAssistantPayloadBuilder.STATE_SCHEDULED,
            "23:00",
            "07:00",
            480,
            10,
            next,
            null,
            HomeAssistantPayloadBuilder.EVENT_SCHEDULE_CHANGED,
            "dev-1",
            "Pixel 9",
            "0.1.0",
            now
        );
        assertEquals(1, enabledJson.getInt("schema_version"));
        assertTrue(enabledJson.getBoolean("enabled"));
        assertEquals("scheduled", enabledJson.getString("state"));
        assertEquals("23:00", enabledJson.getString("bedtime"));
        assertEquals("07:00", enabledJson.getString("wakeup_time"));
        assertEquals(480, enabledJson.getInt("sleep_duration_minutes"));
        assertEquals("2026-12-30T07:00:00+01:00", enabledJson.getString("next_wakeup"));
        assertTrue(enabledJson.isNull("snoozed_until"));

        JSONObject disabledJson = HomeAssistantPayloadBuilder.buildPayload(
            false,
            HomeAssistantPayloadBuilder.STATE_RINGING,
            "23:00",
            "07:00",
            480,
            10,
            next,
            next,
            HomeAssistantPayloadBuilder.EVENT_SCHEDULE_CHANGED,
            "dev-1",
            "Pixel 9",
            "0.1.0",
            now
        );
        assertFalse(disabledJson.getBoolean("enabled"));
        assertEquals("disabled", disabledJson.getString("state"));
        assertTrue(disabledJson.isNull("next_wakeup"));
        assertTrue(disabledJson.isNull("snoozed_until"));
    }

    @Test
    public void configAddressAndApiKeyValidation_buildsExpectedWebhookUrl() {
        assertTrue(HomeAssistantSyncConfig.isValidServerAddress("https://ha.example.com"));
        assertTrue(HomeAssistantSyncConfig.isValidServerAddress("http://homeassistant.local:8123/"));
        assertFalse(HomeAssistantSyncConfig.isValidServerAddress(""));
        assertFalse(HomeAssistantSyncConfig.isValidServerAddress("ftp://ha.example.com"));
        assertFalse(HomeAssistantSyncConfig.isValidServerAddress("not a url"));
        assertFalse(HomeAssistantSyncConfig.isValidServerAddress("https://ha.example.com?foo=bar"));

        assertTrue(HomeAssistantSyncConfig.isValidApiKey("abc123_def-456"));
        assertFalse(HomeAssistantSyncConfig.isValidApiKey(""));
        assertFalse(HomeAssistantSyncConfig.isValidApiKey("has space"));
        assertFalse(HomeAssistantSyncConfig.isValidApiKey("https://ha.example.com/api/webhook/abc"));
        assertFalse(HomeAssistantSyncConfig.isValidApiKey("abc/def"));

        assertEquals(
            "https://ha.example.com/api/webhook/abc123",
            HomeAssistantSyncConfig.buildWebhookUrl("https://ha.example.com/", " abc123 ")
        );
        assertEquals(
            "http://10.0.70.2:8123/api/webhook/key99",
            HomeAssistantSyncConfig.buildWebhookUrl("http://10.0.70.2:8123", "key99")
        );
        assertEquals("", HomeAssistantSyncConfig.buildWebhookUrl("https://ha.example.com", ""));
        assertEquals("", HomeAssistantSyncConfig.buildWebhookUrl("invalid", "key99"));

        assertTrue(HomeAssistantSyncConfig.isCleartextHttp("http://homeassistant.local:8123"));
        assertFalse(HomeAssistantSyncConfig.isCleartextHttp("https://ha.example.com"));

        assertEquals("••••••••cdef", HomeAssistantSyncConfig.maskApiKey("0123456789abcdef"));
        assertEquals("••••", HomeAssistantSyncConfig.maskApiKey("abcd"));
        assertEquals("", HomeAssistantSyncConfig.maskApiKey(""));

        assertArrayEquals(
            new String[]{"https://ha.example.com", "abc123"},
            HomeAssistantSyncConfig.parseLegacyWebhookUrl("https://ha.example.com/api/webhook/abc123")
        );
        assertArrayEquals(
            new String[]{"http://10.0.70.2:8123", "xyz789"},
            HomeAssistantSyncConfig.parseLegacyWebhookUrl("http://10.0.70.2:8123/api/webhook/xyz789/")
        );
        assertNull(HomeAssistantSyncConfig.parseLegacyWebhookUrl("https://ha.example.com/other/path"));
    }
}
