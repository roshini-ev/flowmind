package com.flowmind.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flowmind.backend.config.FlowmindProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Sends alert and recovery messages via the official Telegram Bot API (sendMessage).
 * Failures are logged and never propagated so sensor ingestion is never interrupted.
 */
@Service
public class TelegramNotificationService {

    private static final Logger log = LoggerFactory.getLogger(TelegramNotificationService.class);

    public interface Transport {
        DeliveryResponse postJson(String url, String jsonBody) throws IOException, InterruptedException;
    }

    public record DeliveryResponse(int statusCode, String body) {
    }

    public record SendResult(boolean delivered, int httpStatus, String detail) {
    }

    private final FlowmindProperties properties;
    private final ObjectMapper objectMapper;
    private final Transport transport;
    private volatile Boolean runtimeEnabledOverride;
    private volatile Boolean runtimeRecoveryOverride;
    private volatile Boolean runtimeModerateOverride;

    @Autowired
    public TelegramNotificationService(FlowmindProperties properties, ObjectMapper objectMapper) {
        this(properties, objectMapper, defaultTransport());
    }

    public TelegramNotificationService(FlowmindProperties properties, ObjectMapper objectMapper, Transport transport) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transport = transport;
    }

    private static Transport defaultTransport() {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .build();
        return (url, jsonBody) -> {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new DeliveryResponse(response.statusCode(), response.body());
        };
    }

    public boolean isEnabled() {
        Boolean override = runtimeEnabledOverride;
        return override != null ? override : properties.getTelegram().isEnabled();
    }

    public boolean isNotifyOnRecovery() {
        Boolean override = runtimeRecoveryOverride;
        return override != null ? override : properties.getTelegram().isNotifyOnRecovery();
    }

    public boolean isNotifyOnModerate() {
        Boolean override = runtimeModerateOverride;
        return override != null ? override : properties.getTelegram().isNotifyOnModerate();
    }

    public boolean isConfigured() {
        String token = properties.getTelegram().getBotToken();
        String chatId = properties.getTelegram().getChatId();
        return token != null && !token.isBlank() && chatId != null && !chatId.isBlank();
    }

    public void updateSettings(Boolean enabled, Boolean notifyOnRecovery, Boolean notifyOnModerate) {
        if (enabled != null) {
            this.runtimeEnabledOverride = enabled;
        }
        if (notifyOnRecovery != null) {
            this.runtimeRecoveryOverride = notifyOnRecovery;
        }
        if (notifyOnModerate != null) {
            this.runtimeModerateOverride = notifyOnModerate;
        }
    }

    public SendResult sendTestMessage() {
        String text = String.format(
                "✅ FLOWMIND – TELEGRAM TEST NOTIFICATION%n%nBot connectivity verified.%nTimestamp: %s",
                Instant.now()
        );
        return sendMessage(text, true);
    }

    public SendResult sendMessage(String text) {
        return sendMessage(text, false);
    }

    private SendResult sendMessage(String text, boolean ignoreEnabledFlag) {
        if (!ignoreEnabledFlag && !isEnabled()) {
            return new SendResult(false, 0, "Telegram alerts are disabled.");
        }
        if (!isConfigured()) {
            log.warn("Telegram alert skipped: TELEGRAM_BOT_TOKEN or TELEGRAM_CHAT_ID is not configured.");
            return new SendResult(false, 0, "TELEGRAM_BOT_TOKEN or TELEGRAM_CHAT_ID is not configured.");
        }

        String baseUrl = properties.getTelegram().getApiBaseUrl();
        while (baseUrl.endsWith("/")) {
            baseUrl = baseUrl.substring(0, baseUrl.length() - 1);
        }
        String token = properties.getTelegram().getBotToken().trim();
        String chatId = properties.getTelegram().getChatId().trim();
        String url = baseUrl + "/bot" + token + "/sendMessage";

        try {
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("chat_id", chatId);
            payload.put("text", text);
            String json = objectMapper.writeValueAsString(payload);

            DeliveryResponse response = transport.postJson(url, json);
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                log.info("Telegram alert delivered (HTTP {}).", response.statusCode());
                return new SendResult(true, response.statusCode(), "Telegram message delivered.");
            }
            log.error("Telegram alert failed with HTTP {}: {}", response.statusCode(), response.body());
            return new SendResult(false, response.statusCode(), "Telegram API returned HTTP " + response.statusCode());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            log.error("Telegram alert interrupted: {}", ex.getMessage());
            return new SendResult(false, 0, "Telegram delivery interrupted.");
        } catch (Exception ex) {
            log.error("Telegram alert error: {}", ex.getMessage());
            return new SendResult(false, 0, ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
    }
}
