package com.flowmind.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import com.flowmind.backend.model.SensorReadingEntity;
import com.flowmind.backend.service.BlockageAlertService;
import com.flowmind.backend.service.TelegramNotificationService;
import com.flowmind.backend.service.TelegramNotificationService.DeliveryResponse;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TelegramAlertTest {

    private FlowmindProperties createProps(boolean enabled, boolean recovery, boolean moderate) {
        FlowmindProperties props = new FlowmindProperties();
        props.getTelegram().setEnabled(enabled);
        props.getTelegram().setBotToken("dummy-token");
        props.getTelegram().setChatId("123456789");
        props.getTelegram().setNotifyOnRecovery(recovery);
        props.getTelegram().setNotifyOnModerate(moderate);
        return props;
    }

    private SensorReadingEntity reading(BlockageStatus status, int pulses, double flowLpm) {
        SensorReadingEntity e = new SensorReadingEntity();
        e.setGatewayId("windows-laptop-gateway");
        e.setRecordedAt(Instant.parse("2026-12-08T17:48:00Z"));
        e.setDistanceCm(3.0);
        e.setPulsesPerSecond(pulses);
        e.setTotalPulses(100L);
        e.setFlowRateLpm(flowLpm);
        e.setBlockageStatus(status);
        e.setSensorHealth("BOTH_VALID");
        return e;
    }

    @Test
    void sendsOneSevereAlertOnTransitionAndDeduplicatesRepeatedSevereReadings() {
        List<String> urls = new ArrayList<>();
        List<String> payloads = new ArrayList<>();
        TelegramNotificationService.Transport transport = (url, json) -> {
            urls.add(url);
            payloads.add(json);
            return new DeliveryResponse(200, "{\"ok\":true}");
        };

        var tg = new TelegramNotificationService(createProps(true, true, false), new ObjectMapper(), transport);
        var alertService = new BlockageAlertService(tg);

        // Normal -> no alert
        alertService.evaluateAndNotify(reading(BlockageStatus.NORMAL, 6, 0.80));
        assertEquals(0, payloads.size());

        // Severe transition -> 1 alert
        alertService.evaluateAndNotify(reading(BlockageStatus.SEVERE_BLOCKAGE, 0, 0.0));
        assertEquals(1, payloads.size());
        assertTrue(urls.get(0).endsWith("/botdummy-token/sendMessage"));
        assertTrue(payloads.get(0).contains("SEVERE BLOCKAGE ALERT"));
        assertTrue(payloads.get(0).contains("Pulse Count: 0"));
        assertTrue(payloads.get(0).contains("Device: ESP32"));

        // Repeated severe readings -> NO duplicate alerts
        alertService.evaluateAndNotify(reading(BlockageStatus.SEVERE_BLOCKAGE, 0, 0.0));
        alertService.evaluateAndNotify(reading(BlockageStatus.SEVERE_BLOCKAGE, 0, 0.0));
        assertEquals(1, payloads.size());

        // Recovery to NORMAL -> 1 recovery alert
        alertService.evaluateAndNotify(reading(BlockageStatus.NORMAL, 8, 1.07));
        assertEquals(2, payloads.size());
        assertTrue(payloads.get(1).contains("FLOW RECOVERED (NORMAL)"));
    }

    @Test
    void supportsOptionalModerateAlertsAndRuntimeDisable() {
        List<String> payloads = new ArrayList<>();
        TelegramNotificationService.Transport transport = (url, json) -> {
            payloads.add(json);
            return new DeliveryResponse(200, "{\"ok\":true}");
        };

        var tg = new TelegramNotificationService(createProps(true, false, true), new ObjectMapper(), transport);
        var alertService = new BlockageAlertService(tg);

        alertService.evaluateAndNotify(reading(BlockageStatus.POSSIBLE_BLOCKAGE, 2, 0.27));
        assertEquals(1, payloads.size());
        assertTrue(payloads.get(0).contains("MODERATE BLOCKAGE"));

        // Deduplicate repeated moderate
        alertService.evaluateAndNotify(reading(BlockageStatus.POSSIBLE_BLOCKAGE, 3, 0.40));
        assertEquals(1, payloads.size());

        // Disable at runtime -> severe does not send
        tg.updateSettings(false, null, null);
        alertService.evaluateAndNotify(reading(BlockageStatus.SEVERE_BLOCKAGE, 0, 0.0));
        assertEquals(1, payloads.size());
    }

    @Test
    void telegramFailureNeverThrowsOrInterruptsIngestion() {
        TelegramNotificationService.Transport failingTransport = (url, json) -> {
            throw new IOException("Simulated Telegram network outage");
        };

        var tg = new TelegramNotificationService(createProps(true, true, false), new ObjectMapper(), failingTransport);
        var alertService = new BlockageAlertService(tg);

        assertDoesNotThrow(() -> alertService.evaluateAndNotify(reading(BlockageStatus.SEVERE_BLOCKAGE, 0, 0.0)));
        var testRes = tg.sendTestMessage();
        assertFalse(testRes.delivered());
        assertTrue(testRes.detail().contains("IOException"));
    }
}
