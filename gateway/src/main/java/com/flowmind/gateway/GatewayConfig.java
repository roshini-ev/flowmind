package com.flowmind.gateway;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

/**
 * Loads gateway configuration from environment variables with fallback to a local {@code .env} file.
 */
public record GatewayConfig(
        String backendUrl,
        String apiKey,
        String gatewayId,
        String comPort,
        int baudRate,
        double calibrationFactor,
        int maxRetryQueueSize,
        int reconnectDelayMs
) {
    public static GatewayConfig load(Path envFile) {
        Map<String, String> fileEnv = readDotEnv(envFile);

        String backendUrl = trimTrailingSlash(get("FLOWMIND_BACKEND_URL", fileEnv, "http://localhost:8080"));
        String apiKey = get("FLOWMIND_DEVICE_API_KEY", fileEnv, "");
        String gatewayId = get("FLOWMIND_GATEWAY_ID", fileEnv, "windows-laptop-gateway");
        String comPort = get("FLOWMIND_COM_PORT", fileEnv, "AUTO");
        int baudRate = parseInt(get("FLOWMIND_BAUD_RATE", fileEnv, "115200"), 115200);
        double calibration = parseDouble(get("FLOWMIND_CALIBRATION_FACTOR", fileEnv, "7.5"), 7.5);
        int maxQueue = parseInt(get("FLOWMIND_RETRY_QUEUE_MAX", fileEnv, "500"), 500);
        int reconnectMs = parseInt(get("FLOWMIND_RECONNECT_DELAY_MS", fileEnv, "3000"), 3000);

        return new GatewayConfig(backendUrl, apiKey, gatewayId, comPort, baudRate, calibration, maxQueue, reconnectMs);
    }

    private static String get(String key, Map<String, String> fileEnv, String defaultValue) {
        String envVal = System.getenv(key);
        if (envVal != null && !envVal.isBlank()) {
            return envVal.trim();
        }
        String fileVal = fileEnv.get(key);
        if (fileVal != null && !fileVal.isBlank()) {
            return fileVal.trim();
        }
        return defaultValue;
    }

    static Map<String, String> readDotEnv(Path envFile) {
        Map<String, String> map = new HashMap<>();
        if (envFile == null || !Files.isRegularFile(envFile)) {
            return map;
        }
        try {
            for (String rawLine : Files.readAllLines(envFile)) {
                String line = rawLine.trim();
                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                if ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'"))) {
                    v = v.substring(1, v.length() - 1);
                }
                map.put(k, v);
            }
        } catch (IOException ignored) {
            // Fall back to process environment variables
        }
        return map;
    }

    private static String trimTrailingSlash(String url) {
        String result = url.trim();
        while (result.endsWith("/")) {
            result = result.substring(0, result.length() - 1);
        }
        return result;
    }

    private static int parseInt(String val, int fallback) {
        try {
            return Integer.parseInt(val);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static double parseDouble(String val, double fallback) {
        try {
            return Double.parseDouble(val);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }
}
