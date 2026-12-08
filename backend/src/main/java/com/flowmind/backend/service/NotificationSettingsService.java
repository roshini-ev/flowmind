package com.flowmind.backend.service;

import com.flowmind.backend.model.NotificationSettingsEntity;
import com.flowmind.backend.model.NotificationSettingsRequest;
import com.flowmind.backend.model.NotificationSettingsResponse;
import com.flowmind.backend.repository.NotificationSettingsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class NotificationSettingsService {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"
    );

    private final NotificationSettingsRepository settingsRepository;
    private final EmailDeliveryService emailDeliveryService;

    public NotificationSettingsService(
            NotificationSettingsRepository settingsRepository,
            EmailDeliveryService emailDeliveryService
    ) {
        this.settingsRepository = settingsRepository;
        this.emailDeliveryService = emailDeliveryService;
    }

    @Transactional(readOnly = true)
    public NotificationSettingsResponse getSettings() {
        Optional<NotificationSettingsEntity> existing =
                settingsRepository.findById(NotificationSettingsEntity.DEFAULT_SETTINGS_ID);

        if (existing.isEmpty()) {
            return new NotificationSettingsResponse(
                    false,
                    null,
                    null,
                    false,
                    emailDeliveryService.isMailProviderConfigured(),
                    null,
                    null
            );
        }

        return toResponse(existing.get());
    }

    @Transactional
    public NotificationSettingsResponse updateSettings(NotificationSettingsRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required.");
        }

        Instant now = Instant.now();
        NotificationSettingsEntity entity = settingsRepository
                .findById(NotificationSettingsEntity.DEFAULT_SETTINGS_ID)
                .orElseGet(() -> {
                    NotificationSettingsEntity created = new NotificationSettingsEntity();
                    created.setId(NotificationSettingsEntity.DEFAULT_SETTINGS_ID);
                    created.setEnabled(true);
                    created.setCreatedAt(now);
                    return created;
                });

        String rawEmail = request.recipientEmail();
        if (rawEmail != null) {
            String trimmed = rawEmail.trim();
            if (trimmed.isEmpty() || trimmed.length() > 254 || !EMAIL_PATTERN.matcher(trimmed).matches()) {
                throw new IllegalArgumentException("Invalid email address.");
            }
            entity.setRecipientEmail(trimmed);
        } else if (entity.getRecipientEmail() == null || entity.getRecipientEmail().isBlank()) {
            throw new IllegalArgumentException("Invalid email address.");
        }

        if (request.enabled() != null) {
            entity.setEnabled(request.enabled());
        }

        if (entity.getCreatedAt() == null) {
            entity.setCreatedAt(now);
        }
        entity.setUpdatedAt(now);

        NotificationSettingsEntity saved = settingsRepository.save(entity);
        return toResponse(saved);
    }

    @Transactional(readOnly = true)
    public Optional<String> getActiveRecipientIfEnabled() {
        return settingsRepository.findById(NotificationSettingsEntity.DEFAULT_SETTINGS_ID)
                .filter(NotificationSettingsEntity::isEnabled)
                .map(NotificationSettingsEntity::getRecipientEmail)
                .filter(email -> email != null && !email.isBlank());
    }

    @Transactional(readOnly = true)
    public Optional<String> getSavedRecipient() {
        return settingsRepository.findById(NotificationSettingsEntity.DEFAULT_SETTINGS_ID)
                .map(NotificationSettingsEntity::getRecipientEmail)
                .filter(email -> email != null && !email.isBlank());
    }

    private NotificationSettingsResponse toResponse(NotificationSettingsEntity entity) {
        String email = entity.getRecipientEmail();
        boolean configured = email != null && !email.isBlank();
        return new NotificationSettingsResponse(
                configured,
                email,
                NotificationSettingsResponse.maskEmail(email),
                entity.isEnabled(),
                emailDeliveryService.isMailProviderConfigured(),
                entity.getCreatedAt(),
                entity.getUpdatedAt()
        );
    }
}
