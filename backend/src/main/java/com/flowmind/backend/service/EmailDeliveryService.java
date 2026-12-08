package com.flowmind.backend.service;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

@Service
public class EmailDeliveryService {

    private static final Logger log = LoggerFactory.getLogger(EmailDeliveryService.class);
    private static final DateTimeFormatter READABLE_TIME_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z").withZone(ZoneId.of("UTC"));

    public record BlockageAlertPayload(
            BlockageStatus status,
            String deviceId,
            Double flowRateLpm,
            Double distanceCm,
            Instant detectedAt,
            String explanation
    ) {
    }

    private final ObjectProvider<JavaMailSender> mailSenderProvider;
    private final FlowmindProperties properties;
    private final String mailHost;
    private final String mailUsername;

    public EmailDeliveryService(
            ObjectProvider<JavaMailSender> mailSenderProvider,
            FlowmindProperties properties,
            @Value("${spring.mail.host:}") String mailHost,
            @Value("${spring.mail.username:}") String mailUsername
    ) {
        this.mailSenderProvider = mailSenderProvider;
        this.properties = properties;
        this.mailHost = mailHost;
        this.mailUsername = mailUsername;
    }

    public boolean isMailProviderConfigured() {
        return mailSenderProvider.getIfAvailable() != null
                && mailHost != null
                && !mailHost.isBlank();
    }

    public void sendTestEmail(String recipientEmail) {
        JavaMailSender sender = requireConfiguredSender();
        SimpleMailMessage msg = new SimpleMailMessage();
        applyFromIfPresent(msg);
        msg.setTo(recipientEmail);
        msg.setSubject("FLOWMIND TEST: Email Notifications Configured");
        msg.setText(buildTestEmailBody(recipientEmail, Instant.now()));
        sender.send(msg);
        log.info("Test email accepted by mail provider for recipient {}", recipientEmail);
    }

    @Async("emailTaskExecutor")
    public void sendBlockageAlertAsync(String recipientEmail, BlockageAlertPayload payload) {
        try {
            JavaMailSender sender = mailSenderProvider.getIfAvailable();
            if (sender == null || mailHost == null || mailHost.isBlank()) {
                log.warn("Skipping blockage alert email for {} ({}): mail provider is not configured (MAIL_HOST missing).",
                        payload.deviceId(), payload.status());
                return;
            }
            SimpleMailMessage msg = new SimpleMailMessage();
            applyFromIfPresent(msg);
            msg.setTo(recipientEmail);
            msg.setSubject(buildAlertSubject(payload.status()));
            msg.setText(buildAlertBody(payload));
            sender.send(msg);
            log.info("Blockage alert email ({}) accepted by mail provider for device {} -> {}",
                    payload.status(), payload.deviceId(), recipientEmail);
        } catch (Exception ex) {
            // Never allow email delivery failures to interrupt sensor ingestion or dashboard updates.
            log.error("Failed to send blockage alert email ({}) for device {} to {}: {}",
                    payload.status(), payload.deviceId(), recipientEmail, ex.getMessage());
        }
    }

    private JavaMailSender requireConfiguredSender() {
        JavaMailSender sender = mailSenderProvider.getIfAvailable();
        if (sender == null || mailHost == null || mailHost.isBlank()) {
            throw new IllegalStateException("Email provider is not configured on the server (MAIL_HOST is missing).");
        }
        return sender;
    }

    private void applyFromIfPresent(SimpleMailMessage msg) {
        String configuredFrom = properties.getNotifications().getFromAddress();
        if (configuredFrom != null && !configuredFrom.isBlank()) {
            msg.setFrom(configuredFrom.trim());
        } else if (mailUsername != null && !mailUsername.isBlank()) {
            msg.setFrom(mailUsername.trim());
        }
    }

    static String buildAlertSubject(BlockageStatus status) {
        if (status == BlockageStatus.SEVERE_BLOCKAGE) {
            return "FLOWMIND CRITICAL ALERT: Severe Blockage Detected";
        }
        return "FLOWMIND ALERT: Moderate Blockage Detected";
    }

    static String buildAlertBody(BlockageAlertPayload payload) {
        boolean severe = payload.status() == BlockageStatus.SEVERE_BLOCKAGE;
        String severityLabel = severe
                ? "SEVERE BLOCKAGE - COMPLETE BLOCKAGE"
                : "MODERATE BLOCKAGE - PARTIAL BLOCKAGE";

        String flowText = payload.flowRateLpm() != null
                ? String.format("%.2f L/min", payload.flowRateLpm())
                : "Unavailable";
        String distText = payload.distanceCm() != null
                ? String.format("%.1f cm", payload.distanceCm())
                : "Unavailable";
        String detectedText = payload.detectedAt() != null
                ? READABLE_TIME_FMT.format(payload.detectedAt()) + " (" + payload.detectedAt() + ")"
                : "Unavailable";
        String deviceText = (payload.deviceId() != null && !payload.deviceId().isBlank())
                ? payload.deviceId()
                : "Unknown";

        String conditionSummary = severe
                ? "Severe drainage blockage has been detected. Water flow is critically low with elevated water level."
                : "Early-warning alert: a partial blockage is developing in the drainage channel.";
        if (payload.explanation() != null && !payload.explanation().isBlank()) {
            conditionSummary = conditionSummary + " Details: " + payload.explanation();
        }

        String recommendedAction = severe
                ? "Immediate inspection and clearing of the drainage channel is strongly recommended to prevent overflow or flooding."
                : "Schedule a drainage channel inspection soon and clear accumulating debris before a severe blockage develops.";

        return """
                System: FLOWMIND Smart Drainage Monitoring System
                Severity: %s
                Device ID: %s
                Detected At: %s

                Live Sensor Readings:
                - Water Flow Rate: %s
                - Ultrasonic Distance: %s

                Condition Description:
                %s

                Recommended Action:
                %s
                """.formatted(
                severityLabel,
                deviceText,
                detectedText,
                flowText,
                distText,
                conditionSummary,
                recommendedAction
        );
    }

    private static String buildTestEmailBody(String recipientEmail, Instant sentAt) {
        return """
                System: FLOWMIND Smart Drainage Monitoring System
                Message Type: Test Notification

                This is a test email confirming that your FLOWMIND dashboard notification settings are working properly.
                Recipient: %s
                Sent At: %s

                No blockage event was created and live sensor monitoring was not affected.
                """.formatted(
                recipientEmail,
                READABLE_TIME_FMT.format(sentAt) + " (" + sentAt + ")"
        );
    }
}
