package com.flowmind.backend;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import com.flowmind.backend.service.BlockageClassificationService;
import com.flowmind.backend.service.BlockageClassificationService.SensorSeverity;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class BlockageClassificationServiceTest {

    private static final class MutableClock extends Clock {
        private Instant current = Instant.parse("2026-12-08T12:00:00Z");

        void advanceSeconds(long seconds) {
            current = current.plusSeconds(seconds);
        }

        @Override
        public ZoneId getZone() {
            return ZoneId.of("UTC");
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }

    @Test
    void confirmsNormalAfterTenContinuousSecondsOfVaryingNormalPulses() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // 7 -> 6 -> 4 continuously for 10 seconds -> NORMAL
        var r0 = service.classifyReading("gw-1", 2.0, 7);
        assertEquals(BlockageStatus.SENSOR_ERROR, r0.displayedStatus());
        assertFalse(r0.confirmation().confirmed());
        assertEquals(0, r0.confirmation().elapsedSeconds());

        clock.advanceSeconds(5);
        var r5 = service.classifyReading("gw-1", 5.0, 6);
        assertEquals(BlockageStatus.SENSOR_ERROR, r5.displayedStatus());
        assertEquals(5, r5.confirmation().elapsedSeconds());
        assertEquals("NORMAL FLOW – confirming (5/10 seconds)", r5.confirmation().message());

        clock.advanceSeconds(5); // t=10s
        var r10 = service.classifyReading("gw-1", 9.0, 4);
        assertEquals(BlockageStatus.NORMAL, r10.displayedStatus());
        assertTrue(r10.confirmation().confirmed());
        assertEquals(10, r10.confirmation().elapsedSeconds());
    }

    @Test
    void confirmsModerateAndSevereAfterTenContinuousSecondsEach() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // 3 -> 2 -> 1 continuously for 10 seconds -> MODERATE (POSSIBLE_BLOCKAGE)
        service.classifyReading("gw-2", 2.0, 3);
        clock.advanceSeconds(4);
        var m4 = service.classifyReading("gw-2", 2.0, 2);
        assertFalse(m4.confirmation().confirmed());
        assertEquals(4, m4.confirmation().elapsedSeconds());

        clock.advanceSeconds(6); // t=10s
        var m10 = service.classifyReading("gw-2", 2.0, 1);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, m10.displayedStatus());
        assertTrue(m10.confirmation().confirmed());

        // Transition MODERATE -> SEVERE: 0 continuously for 10 seconds -> SEVERE_BLOCKAGE
        clock.advanceSeconds(2);
        var s0 = service.classifyReading("gw-2", 2.0, 0);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, s0.displayedStatus());
        assertEquals(0, s0.confirmation().elapsedSeconds());

        clock.advanceSeconds(9);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-2", 2.0, 0).displayedStatus());

        clock.advanceSeconds(1); // 10s in SEVERE
        var s10 = service.classifyReading("gw-2", 2.0, 0);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, s10.displayedStatus());
        assertTrue(s10.confirmation().confirmed());
    }

    @Test
    void transitionsNormalToModerateAndSevereToNormalAndResetsOnIntermittentZero() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // Confirm NORMAL
        service.classifyReading("gw-3", 2.0, 6);
        clock.advanceSeconds(10);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-3", 2.0, 6).displayedStatus());

        // Intermittent 0 pulses for 4s then back to NORMAL -> must remain NORMAL
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-3", 2.0, 0).displayedStatus());
        clock.advanceSeconds(4);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-3", 2.0, 0).displayedStatus());
        clock.advanceSeconds(1);
        var backNormal = service.classifyReading("gw-3", 2.0, 5);
        assertEquals(BlockageStatus.NORMAL, backNormal.displayedStatus());
        assertTrue(backNormal.confirmation().confirmed());

        // NORMAL -> MODERATE over 10s
        clock.advanceSeconds(2);
        service.classifyReading("gw-3", 2.0, 2);
        clock.advanceSeconds(10);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-3", 2.0, 2).displayedStatus());

        // MODERATE -> SEVERE over 10s (must not carry previous time)
        clock.advanceSeconds(2);
        service.classifyReading("gw-3", 2.0, 0);
        clock.advanceSeconds(9);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-3", 2.0, 0).displayedStatus());
        clock.advanceSeconds(1);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-3", 2.0, 0).displayedStatus());

        // SEVERE -> NORMAL over 10s
        clock.advanceSeconds(2);
        service.classifyReading("gw-3", 2.0, 5);
        clock.advanceSeconds(9);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-3", 2.0, 5).displayedStatus());
        clock.advanceSeconds(1);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-3", 2.0, 5).displayedStatus());
    }

    @Test
    void suspendsConfirmationSafelyOnInvalidReadingsAndIgnoresUltrasonicChanges() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // Start confirming NORMAL, ultrasonic changes wildly (2.0 -> 5.0 -> 9.0 cm)
        service.classifyReading("gw-4", 2.0, 5);
        clock.advanceSeconds(5);
        var r5 = service.classifyReading("gw-4", 9.0, 6);
        assertEquals(5, r5.confirmation().elapsedSeconds());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, r5.ultrasonicClassification().severity());

        // Missing/invalid flow (-1) suspends confirmation and never counts as 0
        clock.advanceSeconds(2);
        var invalid = service.classifyReading("gw-4", 9.0, -1);
        assertEquals(SensorSeverity.UNAVAILABLE, invalid.flowClassification().severity());
        assertEquals(0, invalid.confirmation().elapsedSeconds());
        assertFalse(invalid.confirmation().confirmed());

        // Resuming NORMAL starts fresh 10s timer from 0
        clock.advanceSeconds(1);
        var resumed = service.classifyReading("gw-4", 9.0, 5);
        assertEquals(0, resumed.confirmation().elapsedSeconds());

        clock.advanceSeconds(10);
        var confirmed = service.classifyReading("gw-4", 9.0, 5);
        assertEquals(BlockageStatus.NORMAL, confirmed.displayedStatus());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, confirmed.ultrasonicClassification().severity());
    }
}
