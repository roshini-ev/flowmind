package com.flowmind.backend.controller;

import com.flowmind.backend.model.NotificationSettingsRequest;
import com.flowmind.backend.model.NotificationSettingsResponse;
import com.flowmind.backend.model.TestEmailResponse;
import com.flowmind.backend.service.EmailDeliveryService;
import com.flowmind.backend.service.NotificationSettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mail.MailException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    private static final Logger log = LoggerFactory.getLogger(NotificationController.class);

    private final NotificationSettingsService settingsService;
    private final EmailDeliveryService emailDeliveryService;

    public NotificationController(
            NotificationSettingsService settingsService,
            EmailDeliveryService emailDeliveryService
    ) {
        this.settingsService = settingsService;
        this.emailDeliveryService = emailDeliveryService;
    }

    @GetMapping("/settings")
    public ResponseEntity<NotificationSettingsResponse> getSettings() {
        return ResponseEntity.ok(settingsService.getSettings());
    }

    @PutMapping("/settings")
    public ResponseEntity<?> updateSettings(@RequestBody NotificationSettingsRequest request) {
        try {
            NotificationSettingsResponse updated = settingsService.updateSettings(request);
            return ResponseEntity.ok(updated);
        } catch (IllegalArgumentException ex) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", ex.getMessage());
            body.put("timestamp", Instant.now());
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
        }
    }

    @PostMapping("/test")
    public ResponseEntity<TestEmailResponse> sendTestEmail() {
        Optional<String> savedRecipient = settingsService.getSavedRecipient();
        if (savedRecipient.isEmpty()) {
            return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(
                    new TestEmailResponse(
                            false,
                            "No recipient email address is saved. Please save an email address first.",
                            null,
                            Instant.now()
                    )
            );
        }

        String recipient = savedRecipient.get();
        try {
            emailDeliveryService.sendTestEmail(recipient);
            return ResponseEntity.ok(
                    new TestEmailResponse(
                            true,
                            "Test email accepted by mail provider for " + recipient,
                            recipient,
                            Instant.now()
                    )
            );
        } catch (IllegalStateException ex) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(
                    new TestEmailResponse(
                            false,
                            ex.getMessage(),
                            recipient,
                            Instant.now()
                    )
            );
        } catch (MailException ex) {
            log.warn("Test email delivery failed for {}: {}", recipient, ex.getMessage());
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY).body(
                    new TestEmailResponse(
                            false,
                            "Mail provider rejected or failed to deliver the test email. Check SMTP configuration and credentials.",
                            recipient,
                            Instant.now()
                    )
            );
        }
    }
}
