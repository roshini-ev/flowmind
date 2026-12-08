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
    void classifiesFlowRateLpmBoundariesAndUltrasonicIndependently() {
        assertEquals(SensorSeverity.NORMAL, BlockageClassificationService.classifyFlowRateLpm(0.91).severity());
        assertEquals(SensorSeverity.REVIEW, BlockageClassificationService.classifyFlowRateLpm(0.90).severity());
        assertEquals(SensorSeverity.REVIEW, BlockageClassificationService.classifyFlowRateLpm(0.85).severity());
        assertEquals(SensorSeverity.REVIEW, BlockageClassificationService.classifyFlowRateLpm(0.80).severity());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, BlockageClassificationService.classifyFlowRateLpm(0.79).severity());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, BlockageClassificationService.classifyFlowRateLpm(0.01).severity());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, BlockageClassificationService.classifyFlowRateLpm(0.0).severity());
        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyFlowRateLpm(-0.1).severity());
        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyFlowRateLpm(null).severity());
        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyFlowRateLpm(Double.NaN).severity());

        // Ultrasonic boundaries remain independent
        assertEquals(SensorSeverity.NORMAL, BlockageClassificationService.classifyUltrasonicSensor(3.9).severity());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, BlockageClassificationService.classifyUltrasonicSensor(4.0).severity());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, BlockageClassificationService.classifyUltrasonicSensor(7.0).severity());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, BlockageClassificationService.classifyUltrasonicSensor(7.1).severity());
    }

    @Test
    void confirmsNormalModerateSevereAfterTenContinuousSeconds() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // 7 pulses (0.93 L/min > 0.90) continuously for 10s -> NORMAL
        var r0 = service.classifyReading("gw-1", 9.0, 7); // ultrasonic SEVERE must NOT affect main status
        assertEquals(BlockageStatus.SENSOR_ERROR, r0.displayedStatus());
        assertFalse(r0.confirmation().confirmed());

        clock.advanceSeconds(10);
        var r10 = service.classifyReading("gw-1", 9.0, 8);
        assertEquals(BlockageStatus.NORMAL, r10.displayedStatus());
        assertTrue(r10.confirmation().confirmed());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, r10.ultrasonicClassification().severity());

        // 5 pulses (0.67 L/min < 0.80) continuously for 10s -> MODERATE (POSSIBLE_BLOCKAGE)
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-1", 2.0, 5).displayedStatus());
        clock.advanceSeconds(10);
        var m10 = service.classifyReading("gw-1", 2.0, 3);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, m10.displayedStatus());
        assertTrue(m10.confirmation().confirmed());

        // 0 pulses (0.00 L/min) continuously for 10s -> SEVERE_BLOCKAGE
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-1", 2.0, 0).displayedStatus());
        clock.advanceSeconds(9);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-1", 2.0, 0).displayedStatus());
        clock.advanceSeconds(1);
        var s10 = service.classifyReading("gw-1", 2.0, 0);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, s10.displayedStatus());
        assertTrue(s10.confirmation().confirmed());
    }

    @Test
    void reviewBandHoldsPreviousConfirmedStatusAndSuspendsWithoutTreatingAsZero() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // Confirm NORMAL (7 pulses = 0.93 L/min)
        service.classifyReading("gw-rev", 2.0, 7);
        clock.advanceSeconds(10);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-rev", 2.0, 7).displayedStatus());

        // 6 pulses = 0.80 L/min (REVIEW band) for 15s -> must HOLD NORMAL, never become SEVERE or MODERATE
        clock.advanceSeconds(2);
        var rev1 = service.classifyReading("gw-rev", 2.0, 6);
        assertEquals(BlockageStatus.NORMAL, rev1.displayedStatus());
        assertEquals(SensorSeverity.REVIEW, rev1.flowClassification().severity());

        clock.advanceSeconds(15);
        var rev2 = service.classifyReading("gw-rev", 2.0, 6);
        assertEquals(BlockageStatus.NORMAL, rev2.displayedStatus());
        assertTrue(rev2.confirmation().message().contains("REVIEW"));
    }

    @Test
    void resetsTimerOnRangeSwitchAndSuspendsOnInvalidReadings() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // Confirm NORMAL
        service.classifyReading("gw-tr", 2.0, 8);
        clock.advanceSeconds(10);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-tr", 2.0, 8).displayedStatus());

        // 5s of MODERATE (2 pulses = 0.27 L/min), interrupted by invalid (-1) -> timer resets
        clock.advanceSeconds(1);
        service.classifyReading("gw-tr", 2.0, 2);
        clock.advanceSeconds(5);
        var inv = service.classifyReading("gw-tr", 2.0, -1);
        assertEquals(BlockageStatus.NORMAL, inv.displayedStatus());
        assertEquals(SensorSeverity.UNAVAILABLE, inv.flowClassification().severity());
        assertEquals(0, inv.confirmation().elapsedSeconds());

        // Resume 0 pulses (SEVERE) -> needs full 10s from scratch
        clock.advanceSeconds(1);
        assertEquals(0, service.classifyReading("gw-tr", 2.0, 0).confirmation().elapsedSeconds());
        clock.advanceSeconds(9);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-tr", 2.0, 0).displayedStatus());
        clock.advanceSeconds(1);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-tr", 2.0, 0).displayedStatus());
    }
}
