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
    void classifiesFlowSensorPulsesExclusivelyRegardlessOfUltrasonicDistance() {
        var service = new BlockageClassificationService(new FlowmindProperties(), new MutableClock());

        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-1", 3.0, 7).displayedStatus());
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-2", 8.0, 14).displayedStatus());
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-3", 3.0, 3).displayedStatus());
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-4", 10.0, 2).displayedStatus());
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-5", 3.0, 0).displayedStatus());
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-6", 15.0, 0).displayedStatus());
        assertEquals(BlockageStatus.SENSOR_ERROR, service.classifyReading("gw-7", 3.0, -1).displayedStatus());
    }

    @Test
    void holdsNormalAndModerateForTenSecondsAndEscalatesToSevereImmediately() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // t=0: NORMAL
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-hold", 3.0, 7).displayedStatus());

        // t=5s: MODERATE -> held at NORMAL
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-hold", 10.0, 2).displayedStatus());

        // t=10s: MODERATE -> updates
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-hold", 10.0, 2).displayedStatus());

        // t=12s: 0 pulses -> IMMEDIATE SEVERE escalation
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-hold", 15.0, 0).displayedStatus());

        // t=17s (5s in SEVERE): 7 pulses -> held at SEVERE
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-hold", 15.0, 7).displayedStatus());

        // t=22s (10s in SEVERE): 7 pulses -> downgrades to NORMAL
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-hold", 15.0, 7).displayedStatus());
    }
}
