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
    void classifiesCombinedDecisionTableMatrix() {
        // 8 pulses/sec + 8 cm -> NORMAL
        var c1 = service.classifyReading("gw-1", 8.0, 8);
        assertEquals(BlockageStatus.NORMAL, c1.displayedStatus());
        assertEquals("NORMAL", c1.displayedStatus().getDisplayName());
        assertEquals(SensorSeverity.NORMAL, c1.flowClassification().severity());
        assertEquals(SensorSeverity.NORMAL, c1.ultrasonicClassification().severity());

        // 8 pulses/sec + 6.5 cm -> REVIEW
        var c2 = service.classifyReading("gw-1", 6.5, 8);
        assertEquals(BlockageStatus.REVIEW, c2.displayedStatus());
        assertEquals("REVIEW", c2.displayedStatus().getDisplayName());
        assertEquals(SensorSeverity.NORMAL, c2.flowClassification().severity());
        assertEquals(SensorSeverity.UNCLASSIFIED, c2.ultrasonicClassification().severity());

        // 8 pulses/sec + 5 cm -> NEEDS CONFIRMATION
        var c3 = service.classifyReading("gw-1", 5.0, 8);
        assertEquals(BlockageStatus.NEEDS_CONFIRMATION, c3.displayedStatus());
        assertEquals("NEEDS CONFIRMATION", c3.displayedStatus().getDisplayName());

        // 7 pulses/sec + any distance -> NEEDS CONFIRMATION
        assertEquals(BlockageStatus.NEEDS_CONFIRMATION, service.classifyReading("gw-1", 8.0, 7).displayedStatus());
        assertEquals(BlockageStatus.NEEDS_CONFIRMATION, service.classifyReading("gw-1", 2.0, 7).displayedStatus());

        // 4 pulses/sec + any distance -> NEEDS CONFIRMATION
        assertEquals(BlockageStatus.NEEDS_CONFIRMATION, service.classifyReading("gw-1", 8.0, 4).displayedStatus());
        assertEquals(BlockageStatus.NEEDS_CONFIRMATION, service.classifyReading("gw-1", 2.0, 4).displayedStatus());

        // 3 pulses/sec + any distance -> MODERATE BLOCKAGE
        var c6 = service.classifyReading("gw-1", 8.0, 3);
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, c6.displayedStatus());
        assertEquals("MODERATE BLOCKAGE", c6.displayedStatus().getDisplayName());
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-1", 2.0, 3).displayedStatus());

        // 1 pulse/sec + any distance -> MODERATE BLOCKAGE
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-1", 8.0, 1).displayedStatus());
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-1", 2.0, 1).displayedStatus());

        // 0 pulses/sec + any distance -> SEVERE BLOCKAGE
        var c8 = service.classifyReading("gw-1", 8.0, 0);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, c8.displayedStatus());
        assertEquals("SEVERE BLOCKAGE", c8.displayedStatus().getDisplayName());
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-1", 2.0, 0).displayedStatus());
    }

    @Test
    void handlesMissingAndInvalidReadingsSafelyWithoutTreatingAsZero() {
        // Unavailable flow (-1) must NOT be treated as 0 pulses (SEVERE_BLOCKAGE)
        var missingFlow = service.classifyReading("gw-1", 8.0, -1);
        assertEquals(BlockageStatus.SENSOR_ERROR, missingFlow.displayedStatus());
        assertEquals(SensorSeverity.UNAVAILABLE, missingFlow.flowClassification().severity());
        assertNull(missingFlow.flowRateLpm());
        assertEquals("PARTIAL_FLOW_UNAVAILABLE", missingFlow.sensorHealth());

        // Unavailable distance with >7 pulses -> NEEDS_CONFIRMATION, ultrasonic UNAVAILABLE
        var missingDistHighFlow = service.classifyReading("gw-1", -1.0, 8);
        assertEquals(BlockageStatus.NEEDS_CONFIRMATION, missingDistHighFlow.displayedStatus());
        assertEquals(SensorSeverity.UNAVAILABLE, missingDistHighFlow.ultrasonicClassification().severity());
        assertEquals("PARTIAL_ULTRASONIC_UNAVAILABLE", missingDistHighFlow.sensorHealth());

        // Unavailable distance with 0 pulses -> still SEVERE_BLOCKAGE (per 0 -> any distance)
        var missingDistZeroFlow = service.classifyReading("gw-1", null, 0);
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, missingDistZeroFlow.displayedStatus());
        assertEquals(SensorSeverity.UNAVAILABLE, missingDistZeroFlow.ultrasonicClassification().severity());

        // Both invalid -> SENSOR_ERROR
        var bothInvalid = service.classifyReading("gw-1", 999.0, -1);
        assertEquals(BlockageStatus.SENSOR_ERROR, bothInvalid.displayedStatus());
        assertEquals("SENSORS_ERROR", bothInvalid.sensorHealth());
    }

    @Test
    void transitionsNormalModerateSevereNormalImmediately() {
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-tr", 8.0, 8).displayedStatus());
        assertEquals(BlockageStatus.POSSIBLE_BLOCKAGE, service.classifyReading("gw-tr", 8.0, 2).displayedStatus());
        assertEquals(BlockageStatus.SEVERE_BLOCKAGE, service.classifyReading("gw-tr", 8.0, 0).displayedStatus());
        assertEquals(BlockageStatus.NORMAL, service.classifyReading("gw-tr", 8.0, 8).displayedStatus());
    }
}
