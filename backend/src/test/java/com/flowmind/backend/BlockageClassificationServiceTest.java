package com.flowmind.backend;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import com.flowmind.backend.service.BlockageClassificationService;
import com.flowmind.backend.service.BlockageClassificationService.SensorSeverity;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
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
    void classifiesFlowAndUltrasonicIndependentlyWithoutOverride() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // Flow > 3 (4 pulses) -> NORMAL; ultrasonic > 7 (9.0 cm) -> SEVERE BLOCKAGE (must NOT override flow)
        var res = service.classifyReading("gw-ind", 9.0, 4);
        assertEquals(SensorSeverity.NORMAL, res.flowClassification().severity());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, res.ultrasonicClassification().severity());
        assertEquals(BlockageStatus.NORMAL, res.displayedStatus());

        // Ultrasonic boundaries: <4 NORMAL, 4-7 MODERATE, >7 SEVERE
        assertEquals(SensorSeverity.NORMAL, BlockageClassificationService.classifyUltrasonicSensor(3.9).severity());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, BlockageClassificationService.classifyUltrasonicSensor(4.0).severity());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, BlockageClassificationService.classifyUltrasonicSensor(7.0).severity());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, BlockageClassificationService.classifyUltrasonicSensor(7.1).severity());
    }

    @Test
    void holdsNormalForTenSecondsDespiteModerateFluctuations() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // t=0: NORMAL (5 pulses)
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-1", 2.0, 5).displayedStatus());

        // t=3s, 6s, 9s: temporary drops to 2-3 pulses (MODERATE) -> must stay NORMAL, while sensor readings update
        clock.advanceSeconds(3);
        var r3 = service.classifyReading("gw-1", 5.0, 2);
        assertEquals(BlockageStatus.NORMAL, r3.displayedStatus());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, r3.flowClassification().severity());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, r3.ultrasonicClassification().severity());

        clock.advanceSeconds(6); // t=9s
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-1", 5.0, 3).displayedStatus());

        // t=10s: hold expired -> switches to MODERATE (POSSIBLE_BLOCKAGE)
        clock.advanceSeconds(1);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-1", 5.0, 2).displayedStatus());
    }

    @Test
    void holdsModerateForTenSecondsDespiteNormalFluctuations() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // t=0: MODERATE (2 pulses)
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-2", 5.0, 2).displayedStatus());

        // t=5s, 9s: temporary jump to 5 pulses (NORMAL) -> must remain MODERATE
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-2", 2.0, 5).displayedStatus());
        clock.advanceSeconds(4);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-2", 2.0, 5).displayedStatus());

        // t=10s: hold expired -> switches to NORMAL
        clock.advanceSeconds(1);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-2", 2.0, 5).displayedStatus());
    }

    @Test
    void escalatesToSevereImmediatelyAndHoldsSevereForTenSecondsBeforeDowngrade() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // t=0: NORMAL
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-3", 2.0, 5).displayedStatus());

        // t=2s: 0 pulses -> IMMEDIATE safety override to SEVERE_BLOCKAGE
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-3", 2.0, 0).displayedStatus());

        // t=7s (5s after SEVERE): 5 pulses -> must remain SEVERE_BLOCKAGE
        clock.advanceSeconds(5);
        var r7 = service.classifyReading("gw-3", 2.0, 5);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, r7.displayedStatus());
        assertEquals(SensorSeverity.NORMAL, r7.flowClassification().severity());

        // t=12s (10s after SEVERE): 5 pulses -> downgrades to NORMAL
        clock.advanceSeconds(5);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-3", 2.0, 5).displayedStatus());
    }
}
