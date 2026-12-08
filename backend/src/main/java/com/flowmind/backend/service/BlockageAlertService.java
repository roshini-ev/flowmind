package com.flowmind.backend.service;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import com.flowmind.backend.model.NotificationAlertStateEntity;
import com.flowmind.backend.model.SensorReadingEntity;
import com.flowmind.backend.repository.NotificationAlertStateRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

@Service
public class BlockageAlertService {

    private final NotificationAlertStateRepository alertStateRepository;
    private final NotificationSettingsService settingsService;
    private final EmailDeliveryService emailDeliveryService;
    private final FlowmindProperties properties;

    public BlockageAlertService(
            NotificationAlertStateRepository alertStateRepository,
            NotificationSettingsService settingsService,
            EmailDeliveryService emailDeliveryService,
            FlowmindProperties properties
    ) {
        this.alertStateRepository = alertStateRepository;
        this.settingsService = settingsService;
        this.emailDeliveryService = emailDeliveryService;
        this.properties = properties;
    }

    @Transactional
    public void evaluateAndNotify(SensorReadingEntity reading) {
        if (reading == null || reading.getGatewayId() == null || reading.getBlockageStatus() == null) {
            return;
        }

        BlockageStatus current = reading.getBlockageStatus();
        Instant now = Instant.now();

        NotificationAlertStateEntity state = alertStateRepository.findById(reading.getGatewayId())
                .orElseGet(() -> {
                    NotificationAlertStateEntity created = new NotificationAlertStateEntity();
                    created.setGatewayId(reading.getGatewayId());
                    created.setUpdatedAt(now);
                    return created;
                });

        // Do not alter alert state on transient sensor errors or startup baseline collection.
        if (current == BlockageStatus.SENSOR_ERROR) {
            return;
        }

        // Returning to NORMAL clears the active alert state so a future blockage can trigger a new email.
        if (current == BlockageStatus.NORMAL) {
            if (state.getLastConfirmedStatus() != BlockageStatus.NORMAL || state.getLastAlertedStatus() != null) {
                state.setLastConfirmedStatus(BlockageStatus.NORMAL);
                state.setLastAlertedStatus(null);
                state.setUpdatedAt(now);
                alertStateRepository.save(state);
            }
            return;
        }

        state.setLastConfirmedStatus(current);
        state.setUpdatedAt(now);

        if (current != BlockageStatus.POSSIBLE_BLOCKAGE && current != BlockageStatus.SEVERE_BLOCKAGE) {
            alertStateRepository.save(state);
            return;
        }

        // Transition-based deduplication: if we already alerted for this exact severity without recovery, skip.
        if (state.getLastAlertedStatus() == current) {
            alertStateRepository.save(state);
            return;
        }

        // Optional cooldown only for non-severe alerts; never delay SEVERE_BLOCKAGE critical alerts.
        long cooldownSec = properties.getNotifications().getCooldownSeconds();
        if (current == BlockageStatus.POSSIBLE_BLOCKAGE
                && cooldownSec > 0
                && state.getLastAlertedAt() != null
                && Duration.between(state.getLastAlertedAt(), now).getSeconds() < cooldownSec) {
            alertStateRepository.save(state);
            return;
        }

        Optional<String> activeRecipient = settingsService.getActiveRecipientIfEnabled();
        if (activeRecipient.isEmpty()) {
            alertStateRepository.save(state);
            return;
        }

        state.setLastAlertedStatus(current);
        state.setLastAlertedAt(now);
        alertStateRepository.save(state);

        emailDeliveryService.sendBlockageAlertAsync(
                activeRecipient.get(),
                new EmailDeliveryService.BlockageAlertPayload(
                        current,
                        reading.getGatewayId(),
                        reading.getFlowRateLpm(),
                        reading.getDistanceCm(),
                        reading.getRecordedAt(),
                        reading.getExplanation()
                )
        );
    }
}
