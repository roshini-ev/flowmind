package com.flowmind.service;

import com.flowmind.model.BlockageStatus;
import com.flowmind.model.SensorData;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

class BlockageDetectorTest {

    private SensorData reading(double distanceCm, int pulses, long totalPulses) {
        return new SensorData(distanceCm, pulses, totalPulses, Instant.now(), false);
    }

    @Test
    void classifiesFlowPrimaryAndUltrasonicSecondaryMatrix() {
        var cfg = BlockageDetector.DetectionConfig.defaults();

        // Normal flow (>= 1.5 L/min, e.g. 14 pulses/s = 1.87 L/min) + Normal level (> 20 cm) -> NORMAL
        assertEquals(BlockageStatus.NORMAL, BlockageDetector.classify(
                BlockageDetector.classifyFlow(1.87, cfg),
                BlockageDetector.classifyWaterLevel(25.0, cfg)
        ));

        // Normal flow + High level (<= 12 cm) -> WATER_LEVEL_WARNING
        assertEquals(BlockageStatus.WATER_LEVEL_WARNING, BlockageDetector.classify(
                BlockageDetector.classifyFlow(1.87, cfg),
                BlockageDetector.classifyWaterLevel(10.0, cfg)
        ));

        // Reduced flow (0.4 < 0.80 < 1.5) + Normal level -> LOW_FLOW_WARNING
        assertEquals(BlockageStatus.LOW_FLOW_WARNING, BlockageDetector.classify(
                BlockageDetector.classifyFlow(0.80, cfg),
                BlockageDetector.classifyWaterLevel(25.0, cfg)
        ));

        // Very low flow (<= 0.4) + Normal level -> LOW_FLOW_WARNING (not assumed blockage)
        assertEquals(BlockageStatus.LOW_FLOW_WARNING, BlockageDetector.classify(
                BlockageDetector.classifyFlow(0.0, cfg),
                BlockageDetector.classifyWaterLevel(25.0, cfg)
        ));

        // Reduced flow + Rising level (12 < 17 <= 20) -> POSSIBLE_BLOCKAGE
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, BlockageDetector.classify(
                BlockageDetector.classifyFlow(0.80, cfg),
                BlockageDetector.classifyWaterLevel(17.0, cfg)
        ));

        // Very low flow + High/Rising level -> SEVERE_BLOCKAGE
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, BlockageDetector.classify(
                BlockageDetector.classifyFlow(0.13, cfg),
                BlockageDetector.classifyWaterLevel(10.0, cfg)
        ));
    }

    @Test
    void movingAverageAndHysteresisPreventSingleFluctuationFalseAlerts() {
        BlockageDetector detector = new BlockageDetector();
        assertEquals(BlockageStatus.SENSOR_ERROR, detector.getDisplayedStatus());

        // Establish NORMAL (14 pulses/s = 1.87 L/min, 26 cm)
        detector.processReading(reading(26.0, 14, 14));
        detector.processReading(reading(26.0, 14, 28));
        var r3 = detector.processReading(reading(26.0, 14, 42));
        assertEquals(BlockageStatus.NORMAL, r3.displayedStatus());
        assertTrue(r3.statusChanged());

        // Single brief drop (1 pulse/s, 10 cm) should NOT trigger blockage
        var spike = detector.processReading(reading(10.0, 1, 43));
        assertEquals(BlockageStatus.NORMAL, spike.displayedStatus());
        assertFalse(spike.statusChanged());

        // Return to normal immediately
        var recovered = detector.processReading(reading(26.0, 14, 57));
        assertEquals(BlockageStatus.NORMAL, recovered.displayedStatus());
        assertFalse(recovered.statusChanged());
    }

    @Test
    void detectsPossibleAndSevereBlockageWithSustainedReadings() {
        BlockageDetector detector = new BlockageDetector();
        // Establish NORMAL
        for (int i = 0; i < 3; i++) {
            detector.processReading(reading(26.0, 14, (i + 1) * 14L));
        }
        assertEquals(BlockageStatus.NORMAL, detector.getDisplayedStatus());

        // Sustained reduced flow (6 pulses/s = 0.80 L/min) + rising level (17 cm) -> POSSIBLE_BLOCKAGE
        BlockageDetector.DetectionResult last = null;
        for (int i = 0; i < 5; i++) {
            last = detector.processReading(reading(17.0, 6, 50L + i * 6L));
        }
        assertNotNull(last);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, last.displayedStatus());

        // Sustained very low flow (1 pulse/s = 0.13 L/min) + high level (8 cm) -> SEVERE_BLOCKAGE
        for (int i = 0; i < 5; i++) {
            last = detector.processReading(reading(8.0, 1, 80L + i));
        }
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, last.displayedStatus());
    }

    @Test
    void handlesMissingSecondaryUltrasonicUsingPrimaryFlow() {
        BlockageDetector detector = new BlockageDetector();
        // Flow normal (14 p/s), ultrasonic invalid (NaN)
        detector.processReading(reading(Double.NaN, 14, 14));
        detector.processReading(reading(Double.NaN, 14, 28));
        var res = detector.processReading(reading(Double.NaN, 14, 42));

        assertEquals(BlockageStatus.NORMAL, res.displayedStatus());
        assertTrue(res.isPartialSensorData());
        assertEquals(BlockageDetector.SensorHealth.PARTIAL_ULTRASONIC_UNAVAILABLE, res.sensorHealth());
    }

    @Test
    void missingPrimaryFlowShowsSensorError() {
        BlockageDetector detector = new BlockageDetector();
        for (int i = 0; i < 3; i++) {
            detector.processReading(reading(26.0, 14, (i + 1) * 14L));
        }
        assertEquals(BlockageStatus.NORMAL, detector.getDisplayedStatus());

        var err = detector.processReading(reading(26.0, SensorData.FLOW_UNAVAILABLE, 42));
        assertEquals(BlockageStatus.SENSOR_ERROR, err.displayedStatus());
        assertTrue(err.statusChanged());
        assertEquals(BlockageDetector.SensorHealth.PARTIAL_FLOW_UNAVAILABLE, err.sensorHealth());
    }
}
