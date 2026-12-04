package com.flowmind.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SensorDataTest {

    @Test
    void parsesValidSerialLine() {
        SensorData data = SensorData.parse("12.4,8,128");
        assertEquals(12.4, data.distanceCm(), 0.0001);
        assertEquals(8, data.pulsesPerSecond());
        assertEquals(128L, data.totalPulses());
        assertTrue(data.isDistanceValid());
        assertFalse(data.simulated());
        assertNotNull(data.timestamp());
        assertEquals(8.0 / 7.5, data.flowRateLpm(), 0.0001);
    }

    @Test
    void parsesWithWhitespaceAndZeroValues() {
        SensorData data = SensorData.parse("  0.0 , 0 , 0  \r\n");
        assertEquals(0.0, data.distanceCm(), 0.0001);
        assertEquals(0, data.pulsesPerSecond());
        assertEquals(0L, data.totalPulses());
        assertTrue(data.isDistanceValid());
    }

    @Test
    void marksUltrasonicErrorTokensAsInvalidDistance() {
        SensorData errData = SensorData.parse("ERR,5,42");
        assertFalse(errData.isDistanceValid());
        assertEquals(5, errData.pulsesPerSecond());
        assertEquals(42L, errData.totalPulses());

        SensorData negativeData = SensorData.parse("-1.0,3,10");
        assertFalse(negativeData.isDistanceValid());

        SensorData outOfRangeData = SensorData.parse("550.0,3,10");
        assertFalse(outOfRangeData.isDistanceValid());
    }

    @Test
    void marksUnavailableFlowTokensAsInvalidFlow() {
        SensorData errFlow = SensorData.parse("25.0,ERR,100");
        assertTrue(errFlow.isDistanceValid());
        assertFalse(errFlow.isFlowValid());
        assertFalse(errFlow.areBothSensorsValid());
        assertEquals(SensorData.FLOW_UNAVAILABLE, errFlow.pulsesPerSecond());

        SensorData blankFlow = SensorData.parse("25.0,,");
        assertTrue(blankFlow.isDistanceValid());
        assertFalse(blankFlow.isFlowValid());
        assertFalse(blankFlow.isTotalPulsesValid());
    }

    @Test
    void rejectsMalformedSerialLines() {
        assertThrows(IllegalArgumentException.class, () -> SensorData.parse(null));
        assertThrows(IllegalArgumentException.class, () -> SensorData.parse("   "));
        assertThrows(IllegalArgumentException.class, () -> SensorData.parse("12.4,8"));
        assertThrows(IllegalArgumentException.class, () -> SensorData.parse("12.4,8,128,99"));
        assertThrows(IllegalArgumentException.class, () -> SensorData.parse("abc,8,128"));
        assertThrows(IllegalArgumentException.class, () -> SensorData.parse("12.4,bad,128"));
        assertThrows(IllegalArgumentException.class, () -> SensorData.parse("12.4,-2,128"));
        assertThrows(IllegalArgumentException.class, () -> SensorData.parse("12.4,8,-10"));
    }
}
