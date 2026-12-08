package com.flowmind.backend;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import com.flowmind.backend.service.BlockageClassificationService;
import com.flowmind.backend.service.BlockageClassificationService.SensorSeverity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BlockageClassificationServiceTest {

    private final BlockageClassificationService service = new BlockageClassificationService(new FlowmindProperties());

    @Test
    void classifiesFlowPulseBoundaryValues() {
        var zero = BlockageClassificationService.classifyFlowSensor(0);
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, zero.severity());
        assertEquals("SEVERE BLOCKAGE", zero.label());

        for (int pulses : new int[]{1, 2, 3}) {
            var res = BlockageClassificationService.classifyFlowSensor(pulses);
            assertEquals(SensorSeverity.MODERATE_BLOCKAGE, res.severity(), "pulses=" + pulses);
            assertEquals("POSSIBLE / MODERATE BLOCKAGE", res.label(), "pulses=" + pulses);
        }

        for (int pulses : new int[]{4, 5}) {
            var res = BlockageClassificationService.classifyFlowSensor(pulses);
            assertEquals(SensorSeverity.NORMAL, res.severity(), "pulses=" + pulses);
            assertEquals("NORMAL FLOW", res.label(), "pulses=" + pulses);
        }

        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyFlowSensor(-1).severity());
    }

    @Test
    void classifiesUltrasonicDistanceBoundaryValues() {
        var severe = BlockageClassificationService.classifyUltrasonicSensor(2.9);
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, severe.severity());
        assertEquals("SEVERE BLOCKAGE", severe.label());

        for (double dist : new double[]{3.0, 5.0, 5.9}) {
            var res = BlockageClassificationService.classifyUltrasonicSensor(dist);
            assertEquals(SensorSeverity.MODERATE_BLOCKAGE, res.severity(), "dist=" + dist);
            assertEquals("MODERATE BLOCKAGE", res.label(), "dist=" + dist);
        }

        for (double dist : new double[]{6.0, 7.0}) {
            var res = BlockageClassificationService.classifyUltrasonicSensor(dist);
            assertEquals(SensorSeverity.UNCLASSIFIED, res.severity(), "dist=" + dist);
            assertEquals("UNCLASSIFIED / REVIEW", res.label(), "dist=" + dist);
        }

        for (double dist : new double[]{7.1, 8.0}) {
            var res = BlockageClassificationService.classifyUltrasonicSensor(dist);
            assertEquals(SensorSeverity.NORMAL, res.severity(), "dist=" + dist);
            assertEquals("NORMAL", res.label(), "dist=" + dist);
        }

        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyUltrasonicSensor(null).severity());
        assertEquals(SensorSeverity.UNAVAILABLE, BlockageClassificationService.classifyUltrasonicSensor(-1.0).severity());
    }

    @Test
    void mainSystemStatusAlwaysFollowsFlowSensorAndUltrasonicNeverOverrides() {
        // Flow NORMAL (4 pulses) + Ultrasonic SEVERE (2.9 cm) -> System MUST remain NORMAL
        var flowNormalDistSevere = service.classifyReading("gw-1", 2.9, 4);
        assertEquals(SensorSeverity.NORMAL, flowNormalDistSevere.flowClassification().severity());
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, flowNormalDistSevere.ultrasonicClassification().severity());
        assertEquals(BlockageStatus.NORMAL, flowNormalDistSevere.displayedStatus());

        // Flow NORMAL (5 pulses) + Ultrasonic UNCLASSIFIED (6.5 cm) -> System MUST remain NORMAL
        var flowNormalDistUnclassified = service.classifyReading("gw-1", 6.5, 5);
        assertEquals(SensorSeverity.NORMAL, flowNormalDistUnclassified.flowClassification().severity());
        assertEquals(SensorSeverity.UNCLASSIFIED, flowNormalDistUnclassified.ultrasonicClassification().severity());
        assertEquals(BlockageStatus.NORMAL, flowNormalDistUnclassified.displayedStatus());

        // Flow MODERATE (2 pulses) + Ultrasonic NORMAL (8.0 cm) -> System MUST be POSSIBLE_BLOCKAGE
        var flowModDistNormal = service.classifyReading("gw-1", 8.0, 2);
        assertEquals(SensorSeverity.MODERATE_BLOCKAGE, flowModDistNormal.flowClassification().severity());
        assertEquals(SensorSeverity.NORMAL, flowModDistNormal.ultrasonicClassification().severity());
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, flowModDistNormal.displayedStatus());

        // Flow SEVERE (0 pulses) + Ultrasonic NORMAL (8.0 cm) -> System MUST be SEVERE_BLOCKAGE
        var flowSevereDistNormal = service.classifyReading("gw-1", 8.0, 0);
        assertEquals(SensorSeverity.SEVERE_BLOCKAGE, flowSevereDistNormal.flowClassification().severity());
        assertEquals(SensorSeverity.NORMAL, flowSevereDistNormal.ultrasonicClassification().severity());
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, flowSevereDistNormal.displayedStatus());
    }
}
