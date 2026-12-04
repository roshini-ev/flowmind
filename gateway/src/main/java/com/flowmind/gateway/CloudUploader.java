package com.flowmind.gateway;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Sends telemetry and heartbeats to the FLOWMIND cloud backend over HTTP/HTTPS,
 * buffering readings in memory and retrying automatically when connectivity is restored.
 */
public class CloudUploader {

    public interface Transport {
        int postJson(String url, String apiKey, String jsonBody) throws IOException, InterruptedException;
    }

    private final GatewayConfig config;
    private final Transport transport;
    private final Deque<String> retryQueue = new ArrayDeque<>();
    private volatile Instant lastSuccessfulUploadAt;
    private volatile String lastUploadError;

    public CloudUploader(GatewayConfig config) {
        this(config, defaultTransport());
    }

    public CloudUploader(GatewayConfig config, Transport transport) {
        this.config = config;
        this.transport = transport;
    }

    private static Transport defaultTransport() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
        return (url, apiKey, jsonBody) -> {
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("X-API-Key", apiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody));
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return response.statusCode();
        };
    }

    /**
     * Enqueues a reading and attempts to flush the queue to {@code /api/v1/readings}.
     * Returns true if the queue was completely flushed.
     */
    public synchronized boolean sendReading(SerialReading reading, String comPort) {
        String payload = reading.toJsonPayload(config.gatewayId(), comPort, true);
        if (retryQueue.size() >= config.maxRetryQueueSize()) {
            retryQueue.removeFirst();
        }
        retryQueue.addLast(payload);
        return flushQueue();
    }

    public synchronized boolean flushQueue() {
        String url = config.backendUrl() + "/api/v1/readings";
        while (!retryQueue.isEmpty()) {
            String next = retryQueue.peekFirst();
            try {
                int status = transport.postJson(url, config.apiKey(), next);
                if (status >= 200 && status < 300) {
                    retryQueue.removeFirst();
                    lastSuccessfulUploadAt = Instant.now();
                    lastUploadError = null;
                } else if (status >= 400 && status < 500 && status != 429) {
                    // Permanent client error (e.g. bad payload or unauthorized) - drop or stop
                    lastUploadError = "HTTP " + status + " from backend";
                    if (status == 400) {
                        retryQueue.removeFirst();
                    }
                    return false;
                } else {
                    lastUploadError = "HTTP " + status + " from backend (will retry)";
                    return false;
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                lastUploadError = "Upload interrupted";
                return false;
            } catch (Exception ex) {
                lastUploadError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
                return false;
            }
        }
        return true;
    }

    public boolean sendHeartbeat(boolean esp32Connected, String comPort, String message) {
        String url = config.backendUrl() + "/api/v1/gateway/heartbeat";
        String portJson = comPort == null ? "null" : "\"" + SerialReading.escapeJson(comPort) + "\"";
        String msgJson = message == null ? "null" : "\"" + SerialReading.escapeJson(message) + "\"";
        String payload = String.format(
                "{\"gatewayId\":\"%s\",\"esp32Connected\":%s,\"comPort\":%s,\"message\":%s}",
                SerialReading.escapeJson(config.gatewayId()),
                esp32Connected,
                portJson,
                msgJson
        );
        try {
            int status = transport.postJson(url, config.apiKey(), payload);
            if (status >= 200 && status < 300) {
                lastUploadError = null;
                return true;
            }
            lastUploadError = "Heartbeat HTTP " + status;
            return false;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception ex) {
            lastUploadError = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            return false;
        }
    }

    public int getPendingQueueSize() {
        return retryQueue.size();
    }

    public Instant getLastSuccessfulUploadAt() {
        return lastSuccessfulUploadAt;
    }

    public String getLastUploadError() {
        return lastUploadError;
    }
}
