package com.flowmind.service;

import com.flowmind.model.BlockageStatus;
import com.flowmind.model.SensorData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SimulationServiceTest {

    @Test
    void presetsGenerateExpectedClassificationRanges() {
        SimulationService sim = new SimulationService();
        sim.setJitterEnabled(false);
        var cfg = BlockageDetector.DetectionConfig.defaults();

        sim.setNormalPreset();
        SensorData normal = sim.nextReading();
        assertTrue(normal.simulated());
        assertEquals(BlockageStatus.NORMAL, BlockageDetector.classify(
                BlockageDetector.classifyFlow(normal.flowRateLpm(cfg.calibrationFactor()), cfg),
                BlockageDetector.classifyWaterLevel(normal.distanceCm(), cfg)
        ));

        sim.setMinorBlockagePreset();
        SensorData minor = sim.nextReading();
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, BlockageDetector.classify(
                BlockageDetector.classifyFlow(minor.flowRateLpm(cfg.calibrationFactor()), cfg),
                BlockageDetector.classifyWaterLevel(minor.distanceCm(), cfg)
        ));

        sim.setModerateBlockagePreset();
        SensorData moderate = sim.nextReading();
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, BlockageDetector.classify(
                BlockageDetector.classifyFlow(moderate.flowRateLpm(cfg.calibrationFactor()), cfg),
                BlockageDetector.classifyWaterLevel(moderate.distanceCm(), cfg)
        ));

        sim.setSevereBlockagePreset();
        SensorData severe = sim.nextReading();
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, BlockageDetector.classify(
                BlockageDetector.classifyFlow(severe.flowRateLpm(cfg.calibrationFactor()), cfg),
                BlockageDetector.classifyWaterLevel(severe.distanceCm(), cfg)
        ));

        sim.setSimulateSensorError(true);
        SensorData error = sim.nextReading();
        assertFalse(error.isDistanceValid());
        assertTrue(error.isFlowValid());
        // Primary flow is still valid, so ultrasonic unavailable falls back to primary flow
        assertEquals(BlockageStatus.LOW_FLOW_WARNING, BlockageDetector.classify(
                BlockageDetector.classifyFlow(error.flowRateLpm(cfg.calibrationFactor()), cfg),
                BlockageDetector.classifyWaterLevel(error.distanceCm(), cfg)
        ));

        sim.setSimulateFlowUnavailable(true);
        SensorData flowErr = sim.nextReading();
        assertFalse(flowErr.isFlowValid());
        assertEquals(BlockageStatus.SENSOR_ERROR, BlockageDetector.classify(
                BlockageDetector.classifyFlow(flowErr.flowRateLpm(cfg.calibrationFactor()), cfg),
                BlockageDetector.classifyWaterLevel(flowErr.distanceCm(), cfg)
        ));
    }

    @Test
    void accumulatesTotalPulsesAcrossReadings() {
        SimulationService sim = new SimulationService();
        sim.setJitterEnabled(false);
        sim.setTargetPulsesPerSecond(10);

        SensorData first = sim.nextReading();
        SensorData second = sim.nextReading();
        assertEquals(10L, first.totalPulses());
        assertEquals(20L, second.totalPulses());
    }
}
