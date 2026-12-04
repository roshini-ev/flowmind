package com.flowmind.gateway;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class SerialReadingAndUploaderTest {

    @Test
    void parsesValidAndUnavailableSerialLines() {
        SerialReading valid = SerialReading.parse("18.5,15,300");
        assertEquals(18.5, valid.distanceCm(), 0.001);
        assertEquals(15, valid.pulsesPerSecond());
        assertEquals(300L, valid.totalPulses());
        assertEquals(2.0, valid.flowRateLpm(7.5), 0.001);

        SerialReading noDist = SerialReading.parse("ERR,12,312");
        assertNull(noDist.distanceCm());
        assertEquals(12, noDist.pulsesPerSecond());

        SerialReading noFlow = SerialReading.parse("24.0,ERR,312");
        assertEquals(24.0, noFlow.distanceCm(), 0.001);
        assertEquals(SerialReading.FLOW_UNAVAILABLE, noFlow.pulsesPerSecond());
        assertTrue(Double.isNaN(noFlow.flowRateLpm(7.5)));
    }

    @Test
    void rejectsStartupMessagesAndInvalidSerialLines() {
        assertThrows(IllegalArgumentException.class, () -> SerialReading.parse("ESP32-S3 Booting..."));
        assertThrows(IllegalArgumentException.class, () -> SerialReading.parse("12.4,8"));
        assertThrows(IllegalArgumentException.class, () -> SerialReading.parse("12.4,-3,100"));
        assertThrows(IllegalArgumentException.class, () -> SerialReading.parse("   "));
    }

    @Test
    void buffersFailedUploadsAndFlushesWhenConnectivityReturns() {
        GatewayConfig config = new GatewayConfig(
                "https://api.example.com",
                "secret-key",
                "gw-1",
                "COM3",
                115200,
                7.5,
                10,
                1000
        );

        AtomicBoolean online = new AtomicBoolean(false);
        List<String> delivered = new ArrayList<>();

        CloudUploader.Transport transport = (url, apiKey, jsonBody) -> {
            assertEquals("secret-key", apiKey);
            if (!online.get()) {
                throw new IOException("Simulated internet outage");
            }
            delivered.add(jsonBody);
            return 201;
        };

        CloudUploader uploader = new CloudUploader(config, transport);

        // Two readings while offline -> queued
        assertFalse(uploader.sendReading(SerialReading.parse("25.0,14,14"), "COM3"));
        assertFalse(uploader.sendReading(SerialReading.parse("24.5,14,28"), "COM3"));
        assertEquals(2, uploader.getPendingQueueSize());
        assertNull(uploader.getLastSuccessfulUploadAt());

        // Connectivity restored -> third reading flushes all 3 in order
        online.set(true);
        assertTrue(uploader.sendReading(SerialReading.parse("24.0,15,43"), "COM3"));
        assertEquals(0, uploader.getPendingQueueSize());
        assertEquals(3, delivered.size());
        assertNotNull(uploader.getLastSuccessfulUploadAt());
        assertNull(uploader.getLastUploadError());
    }
}
