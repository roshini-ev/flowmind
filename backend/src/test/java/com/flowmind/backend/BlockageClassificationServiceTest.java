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
    void classifiesExactFlowRateBoundariesAndUltrasonicIndependently() {
        // 1.20, 0.90, 0.81 -> NORMAL FLOW
        for (double flow : new double[]{1.20, 0.90, 0.81}) {
            var res = BlockageClassificationService.classifyFlowRateLpm(flow);
            assertEquals(SensorSeverity.NORMAL, res.severity(), "flow=" + flow);
            assertEquals("NORMAL FLOW", res.label(), "flow=" + flow);
        }

        // 0.80, 0.50, 0.10 -> MODERATE BLOCKAGE
        for (double flow : new double[]{0.80, 0.50, 0.10}) {
            var res = BlockageClassificationService.classifyFlowRateLpm(flow);
            assertEquals(SensorSeverity.MODERATE_BLOCKAGE, res.severity(), "flow=" + flow);
            assertEquals("MODERATE BLOCKAGE", res.label(), "flow=" + flow);
        }

        // 0.00 -> SEVERE BLOCKAGE
        var zero = BlockageClassificationService.classifyFlowRateLpm(0.00);
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, zero.severity());
        assertEquals("SEVERE BLOCKAGE", zero.label());

        // Missing / invalid -> UNAVAILABLE (never treated as zero)
        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyFlowRateLpm(null).severity());
        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyFlowRateLpm(-0.1).severity());
        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyFlowRateLpm(Double.NaN).severity());
        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyFlowRateLpm(Double.POSITIVE_INFINITY).severity());

        // Ultrasonic secondary classification remains independent
        assertEquals(SensorSeverity.NORMAL, BlockageClassificationService.classifyUltrasonicSensor(3.9).severity());
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, BlockageClassificationService.classifyUltrasonicSensor(5.0).severity());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, BlockageClassificationService.classifyUltrasonicSensor(8.0).severity());
    }

    @Test
    void confirmsNormalModerateSevereAfterTenContinuousSecondsAndHoldsEachTenSeconds() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // 7 pulses (0.93 L/min > 0.80) continuously for 10s -> NORMAL (even with ultrasonic 15 cm SEVERE)
        var n0 = service.classifyReading("gw-1", 15.0, 7);
        assertEquals(BlockageStatus.SENSOR_ERROR, n0.displayedStatus());
        assertFalse(n0.confirmation().confirmed());

        clock.advanceSeconds(10);
        var n10 = service.classifyReading("gw-1", 15.0, 7);
        assertEquals(BlockageStatus.NORMAL, n10.displayedStatus());
        assertTrue(n10.confirmation().confirmed());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, n10.ultrasonicClassification().severity());

        // 6 pulses (0.80 L/min <= 0.80) continuously for 10s -> MODERATE BLOCKAGE
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-1", 2.0, 6).displayedStatus());
        clock.advanceSeconds(9);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-1", 2.0, 6).displayedStatus());
        clock.advanceSeconds(1);
        var m10 = service.classifyReading("gw-1", 2.0, 1);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, m10.displayedStatus());
        assertEquals("MODERATE BLOCKAGE", m10.displayedStatus().getDisplayName());

        // 0 pulses (0.00 L/min) continuously for 10s -> SEVERE BLOCKAGE
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-1", 2.0, 0).displayedStatus());
        clock.advanceSeconds(9);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-1", 2.0, 0).displayedStatus());
        clock.advanceSeconds(1);
        var s10 = service.classifyReading("gw-1", 2.0, 0);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, s10.displayedStatus());
        assertEquals("SEVERE BLOCKAGE", s10.displayedStatus().getDisplayName());

        // SEVERE -> NORMAL requires 10 continuous seconds of > 0.80 L/min
        clock.advanceSeconds(2);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-1", 2.0, 7).displayedStatus());
        clock.advanceSeconds(10);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-1", 2.0, 7).displayedStatus());
    }

    @Test
    void resetsTimerOnRangeSwitchAndSuspendsOnInvalidReadings() {
        var clock = new MutableClock();
        var service = new BlockageClassificationService(new FlowmindProperties(), clock);

        // Confirm NORMAL
        service.classifyReading("gw-2", 2.0, 8);
        clock.advanceSeconds(10);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-2", 2.0, 8).displayedStatus());

        // 6s of MODERATE (0.80 L/min), interrupted by invalid (-1) -> timer resets
        clock.advanceSeconds(1);
        service.classifyReading("gw-2", 2.0, 6);
        clock.advanceSeconds(6);
        var inv = service.classifyReading("gw-2", 2.0, -1);
        assertEquals(BlockageStatus.NORMAL, inv.displayedStatus());
        assertEquals(SensorSeverity.UNAVAILABLE, inv.flowClassification().severity());
        assertEquals(0, inv.confirmation().elapsedSeconds());

        // Enter SEVERE (0.00 L/min) -> needs full 10s
        clock.advanceSeconds(1);
        assertEquals(0, service.classifyReading("gw-2", 2.0, 0).confirmation().elapsedSeconds());
        clock.advanceSeconds(9);
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-2", 2.0, 0).displayedStatus());
        clock.advanceSeconds(1);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-2", 2.0, 0).displayedStatus());
    }
}
