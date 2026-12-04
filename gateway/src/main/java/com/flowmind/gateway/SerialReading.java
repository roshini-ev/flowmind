package com.flowmind.gateway;

import java.time.Instant;
import java.util.Locale;

/**
 * Parses and represents a single ESP32 serial telemetry line: {@code distance,pulses,totalPulses}.
 */
public record SerialReading(
        Double distanceCm,
        int pulsesPerSecond,
        long totalPulses,
        Instant timestamp
) {
    public static final double MAX_VALID_DISTANCE_CM = 500.0;
    public static final int FLOW_UNAVAILABLE = -1;
    public static final long TOTAL_PULSES_UNAVAILABLE = -1L;

    public double flowRateLpm(double calibrationFactor) {
        if (pulsesPerSecond < 0 || calibrationFactor <= 0.0 || Double.isNaN(calibrationFactor)) {
            return Double.NaN;
        }
        return pulsesPerSecond / calibrationFactor;
    }

    public static SerialReading parse(String rawLine) {
        if (rawLine == null || rawLine.isBlank()) {
            throw new IllegalArgumentException("Empty serial line");
        }
        String trimmed = rawLine.trim();
        String[] parts = trimmed.split(",", -1);
        if (parts.length != 3) {
            throw new IllegalArgumentException("Expected 3 comma-separated values, got " + parts.length);
        }

        Double distance = parseDistance(parts[0].trim());
        int pulses = parsePulses(parts[1].trim());
        long total = parseTotalPulses(parts[2].trim());
        return new SerialReading(distance, pulses, total, Instant.now());
    }

    public String toJsonPayload(String gatewayId, String comPort, boolean esp32Connected) {
        String distJson = distanceCm == null ? "null" : String.format(Locale.US, "%.2f", distanceCm);
        String portJson = comPort == null ? "null" : "\"" + escapeJson(comPort) + "\"";
        return String.format(
                Locale.US,
                "{\"gatewayId\":\"%s\",\"distanceCm\":%s,\"pulsesPerSecond\":%d,\"totalPulses\":%d,\"timestamp\":\"%s\",\"simulated\":false,\"esp32Connected\":%s,\"comPort\":%s}",
                escapeJson(gatewayId),
                distJson,
                pulsesPerSecond,
                totalPulses,
                timestamp.toString(),
                esp32Connected,
                portJson
        );
    }

    private static boolean isUnavailableToken(String token) {
        return token.isEmpty()
                || token.equalsIgnoreCase("ERR")
                || token.equalsIgnoreCase("ERROR")
                || token.equalsIgnoreCase("NAN")
                || token.equalsIgnoreCase("NULL")
                || token.equalsIgnoreCase("NA");
    }

    private static Double parseDistance(String token) {
        if (isUnavailableToken(token)) {
            return null;
        }
        try {
            double value = Double.parseDouble(token);
            if (Double.isNaN(value) || Double.isInfinite(value) || value < 0.0 || value > MAX_VALID_DISTANCE_CM) {
                return null;
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid distance value: '" + token + "'", ex);
        }
    }

    private static int parsePulses(String token) {
        if (isUnavailableToken(token)) {
            return FLOW_UNAVAILABLE;
        }
        try {
            int value = Integer.parseInt(token);
            if (value == FLOW_UNAVAILABLE) {
                return FLOW_UNAVAILABLE;
            }
            if (value < 0) {
                throw new IllegalArgumentException("pulses cannot be negative: " + value);
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid pulses value: '" + token + "'", ex);
        }
    }

    private static long parseTotalPulses(String token) {
        if (isUnavailableToken(token)) {
            return TOTAL_PULSES_UNAVAILABLE;
        }
        try {
            long value = Long.parseLong(token);
            if (value == TOTAL_PULSES_UNAVAILABLE) {
                return TOTAL_PULSES_UNAVAILABLE;
            }
            if (value < 0) {
                throw new IllegalArgumentException("totalPulses cannot be negative: " + value);
            }
            return value;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid totalPulses value: '" + token + "'", ex);
        }
    }

    static String escapeJson(String s) {
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
