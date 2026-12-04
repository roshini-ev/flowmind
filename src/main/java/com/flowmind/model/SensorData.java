package com.flowmind.model;

import java.time.Instant;

/**
 * Immutable snapshot of a single reading from the ESP32 sensors.
 * Format received over serial: {@code distance,pulses,totalPulses}
 */
public record SensorData(
        double distanceCm,
        int pulsesPerSecond,
        long totalPulses,
        Instant timestamp,
        boolean simulated
) {
    public static final double MAX_VALID_DISTANCE_CM = 500.0;
    public static final int FLOW_UNAVAILABLE = -1;
    public static final long TOTAL_PULSES_UNAVAILABLE = -1L;
    public static final double DEFAULT_YFS201_CALIBRATION_FACTOR = 7.5;

    /**
     * Converts {@code pulsesPerSecond} into flow rate in litres per minute (L/min)
     * using the provided YF-S201 calibration factor ({@code pulses/sec = factor * L/min}).
     */
    public double flowRateLpm(double calibrationFactor) {
        if (!isFlowValid() || calibrationFactor <= 0.0 || Double.isNaN(calibrationFactor)) {
            return Double.NaN;
        }
        return pulsesPerSecond / calibrationFactor;
    }

    /**
     * Converts {@code pulsesPerSecond} into flow rate in L/min using the default YF-S201 factor (7.5).
     */
    public double flowRateLpm() {
        return flowRateLpm(DEFAULT_YFS201_CALIBRATION_FACTOR);
    }

    /**
     * Returns true if the ultrasonic distance reading is finite and within
     * a physically plausible HC-SR04 measurement range [0, 500] cm.
     */
    public boolean isDistanceValid() {
        return !Double.isNaN(distanceCm)
                && !Double.isInfinite(distanceCm)
                && distanceCm >= 0.0
                && distanceCm <= MAX_VALID_DISTANCE_CM;
    }

    /**
     * Returns true if the YF-S401 flow pulses/sec reading is available and non-negative.
     */
    public boolean isFlowValid() {
        return pulsesPerSecond >= 0;
    }

    /**
     * Returns true if the cumulative pulse count is available and non-negative.
     */
    public boolean isTotalPulsesValid() {
        return totalPulses >= 0;
    }

    /**
     * Returns true if both ultrasonic distance and water flow readings are valid.
     */
    public boolean areBothSensorsValid() {
        return isDistanceValid() && isFlowValid();
    }

    /**
     * Parses a comma-separated serial line in the format {@code distance,pulses,totalPulses}.
     *
     * @param rawLine raw line received from serial
     * @return parsed {@link SensorData}
     * @throws IllegalArgumentException if the line is null, blank, or structurally invalid
     */
    public static SensorData parse(String rawLine) {
        if (rawLine == null || rawLine.isBlank()) {
            throw new IllegalArgumentException("Empty serial line");
        }

        String trimmed = rawLine.trim();
        String[] parts = trimmed.split(",", -1);
        if (parts.length != 3) {
            throw new IllegalArgumentException(
                    "Expected 3 comma-separated values (distance,pulses,totalPulses), got " + parts.length
                            + " in '" + trimmed + "'"
            );
        }

        double distance = parseDistanceField(parts[0].trim());
        int pulses = parseFlowPulsesField(parts[1].trim(), "pulses");
        long totalPulses = parseTotalPulsesField(parts[2].trim(), "totalPulses");

        return new SensorData(distance, pulses, totalPulses, Instant.now(), false);
    }

    private static boolean isUnavailableToken(String token) {
        return token.isEmpty()
                || token.equalsIgnoreCase("ERR")
                || token.equalsIgnoreCase("ERROR")
                || token.equalsIgnoreCase("NAN")
                || token.equalsIgnoreCase("NULL")
                || token.equalsIgnoreCase("NA");
    }

    private static double parseDistanceField(String token) {
        if (isUnavailableToken(token)) {
            return Double.NaN;
        }
        try {
            return Double.parseDouble(token);
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid ultrasonic distance value: '" + token + "'", ex);
        }
    }

    private static int parseFlowPulsesField(String token, String fieldName) {
        if (isUnavailableToken(token)) {
            return FLOW_UNAVAILABLE;
        }
        try {
            int value = Integer.parseInt(token);
            if (value == FLOW_UNAVAILABLE) {
                return FLOW_UNAVAILABLE;
            }
            if (value < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative: " + value);
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid " + fieldName + " integer value: '" + token + "'", ex);
        }
    }

    private static long parseTotalPulsesField(String token, String fieldName) {
        if (isUnavailableToken(token)) {
            return TOTAL_PULSES_UNAVAILABLE;
        }
        try {
            long value = Long.parseLong(token);
            if (value == TOTAL_PULSES_UNAVAILABLE) {
                return TOTAL_PULSES_UNAVAILABLE;
            }
            if (value < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative: " + value);
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid " + fieldName + " long value: '" + token + "'", ex);
        }
    }
}
