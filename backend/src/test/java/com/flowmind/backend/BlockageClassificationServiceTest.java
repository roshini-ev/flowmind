package com.flowmind.backend;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import com.flowmind.backend.service.BlockageClassificationService;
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
    void verifiesAllSevenFlowOnlyTestCasesRegardlessOfUltrasonicDistance() {
        // Fresh gateway per case so 10s hold doesn't mask initial classification
        var service = new BlockageClassificationService(new FlowmindProperties(), new MutableClock());

        // 7 pulses + 3 cm -> NORMAL
        var c1 = service.classifyReading("gw-c1", 3.0, 7);
        assertEquals(BlockageStatus.NORMAL, c1.displayedStatus());
        assertEquals("NORMAL FLOW", c1.displayedStatus().getDisplayName());

        // 14 pulses + 8 cm -> NORMAL
        var c2 = service.classifyReading("gw-c2", 8.0, 14);
        assertEquals(BlockageStatus.NORMAL, c2.displayedStatus());

        // 13 pulses + 12 cm -> NORMAL
        var c3 = service.classifyReading("gw-c3", 12.0, 13);
        assertEquals(BlockageStatus.NORMAL, c3.displayedStatus());

        // 3 pulses + 3 cm -> MODERATE
        var c4 = service.classifyReading("gw-c4", 3.0, 3);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, c4.displayedStatus());
        assertEquals("MODERATE BLOCKAGE", c4.displayedStatus().getDisplayName());

        // 2 pulses + 10 cm -> MODERATE
        var c5 = service.classifyReading("gw-c5", 10.0, 2);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, c5.displayedStatus());

        // 0 pulses + 3 cm -> SEVERE
        var c6 = service.classifyReading("gw-c6", 3.0, 0);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, c6.displayedStatus());
        assertEquals("SEVERE BLOCKAGE", c6.displayedStatus().getDisplayName());

        // 0 pulses + 15 cm -> SEVERE
        var c7 = service.classifyReading("gw-c7", 15.0, 0);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, c7.displayedStatus());
    }

    @Test
    void holdsNormalAndModerateForTenSecondsAndEscalatesToSevereImmediately() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // t=0: NORMAL (7 pulses, 3 cm)
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-hold", 3.0, 7).displayedStatus());

        // t=5s: drops to 2 pulses (MODERATE) -> held at NORMAL until t=10s
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-hold", 10.0, 2).displayedStatus());

        // t=10s: 2 pulses -> updates to MODERATE
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-hold", 10.0, 2).displayedStatus());

        // t=12s (only 2s in MODERATE): jumps to 7 pulses (NORMAL) -> held at MODERATE
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-hold", 3.0, 7).displayedStatus());

        // t=14s: 0 pulses -> IMMEDIATE escalation to SEVERE BLOCKAGE
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-hold", 3.0, 0).displayedStatus());

        // t=19s (5s in SEVERE): 7 pulses -> held at SEVERE for at least 10s
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-hold", 15.0, 7).displayedStatus());

        // t=24s (10s in SEVERE): 7 pulses -> downgrades to NORMAL
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-hold", 15.0, 7).displayedStatus());
    }

    @Test
    void handlesUnavailableFlowSafelyWithoutTreatingAsZero() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        var err = service.classifyReading("gw-err", 3.0, -1);
        assertEquals(BlockageStatus.SENSOR_ERROR, err.displayedStatus());
        assertNull(err.flowRateLpm());
    }
}
