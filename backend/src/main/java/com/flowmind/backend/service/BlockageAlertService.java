package com.flowmind.backend.service;

import com.flowmind.backend.model.BlockageStatus;
import com.flowmind.backend.model.SensorReadingEntity;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Evaluates flow-only confirmed classification transitions and sends deduplicated
 * Telegram alerts for SEVERE BLOCKAGE, optional MODERATE BLOCKAGE, and NORMAL recovery.
 */
@Service
public class BlockageAlertService {

    private static final Logger log = LoggerFactory.getLogger(BlockageAlertService.class);

    private static final class GatewayAlertState {
        boolean severeAlertActive = false;
        boolean moderateAlertActive = false;
    }

    private final TelegramNotificationService telegramService;
    private final Map<String, GatewayAlertState> states = new ConcurrentHashMap<>();

    public BlockageAlertService(TelegramNotificationService telegramService) {
        this.telegramService = telegramService;
    }

    public void evaluateAndNotify(SensorReadingEntity reading) {
        if (reading == null || reading.getBlockageStatus() == null) {
            return;
        }
        String gatewayId = reading.getGatewayId() != null ? reading.getGatewayId() : "default";
        GatewayAlertState state = states.computeIfAbsent(gatewayId, k -> new GatewayAlertState());
        BlockageStatus status = reading.getBlockageStatus();

        String messageToSend = null;
        synchronized (state) {
            if (status == BlockageStatus.SEVERE_BLOCKAGE) {
                if (!state.severeAlertActive) {
                    state.severeAlertActive = true;
                    state.moderateAlertActive = false;
                    messageToSend = formatSevereAlert(reading);
                }
            } else if (status == BlockageStatus.POSSIBLE_BLOCKAGE) {
                if (telegramService.isNotifyOnModerate() && !state.moderateAlertActive) {
                    state.moderateAlertActive = true;
                    messageToSend = formatModerateAlert(reading);
                }
            } else if (status == BlockageStatus.NORMAL) {
                boolean wasAlerting = state.severeAlertActive || state.moderateAlertActive;
                state.severeAlertActive = false;
                state.moderateAlertActive = false;
                if (wasAlerting && telegramService.isNotifyOnRecovery()) {
                    messageToSend = formatRecoveryAlert(reading);
                }
            }
        }

        if (messageToSend != null) {
            try {
                telegramService.sendMessage(messageToSend);
            } catch (Exception ex) {
                log.error("Unexpected error dispatching Telegram alert: {}", ex.getMessage());
            }
        }
    }

    static String formatSevereAlert(SensorReadingEntity reading) {
        String flowStr = reading.getFlowRateLpm() != null
                ? String.format(Locale.US, "%.2f L/min", reading.getFlowRateLpm())
                : "N/A";
        return String.format(
                Locale.US,
                "🚨 FLOWMIND – SEVERE BLOCKAGE ALERT%n%n"
                        + "Status: SEVERE BLOCKAGE%n"
                        + "Flow Rate: %s%n"
                        + "Pulse Count: %d%n"
                        + "Device: ESP32%n"
                        + "Timestamp: %s%n%n"
                        + "Immediate inspection required.",
                flowStr,
                reading.getPulsesPerSecond(),
                reading.getRecordedAt()
        );
    }

    static String formatModerateAlert(SensorReadingEntity reading) {
        String flowStr = reading.getFlowRateLpm() != null
                ? String.format(Locale.US, "%.2f L/min", reading.getFlowRateLpm())
                : "N/A";
        return String.format(
                Locale.US,
                "⚠️ FLOWMIND – MODERATE BLOCKAGE ALERT%n%n"
                        + "Status: MODERATE BLOCKAGE%n"
                        + "Flow Rate: %s%n"
                        + "Pulse Count: %d%n"
                        + "Device: ESP32%n"
                        + "Timestamp: %s",
                flowStr,
                reading.getPulsesPerSecond(),
                reading.getRecordedAt()
        );
    }

    static String formatRecoveryAlert(SensorReadingEntity reading) {
        String flowStr = reading.getFlowRateLpm() != null
                ? String.format(Locale.US, "%.2f L/min", reading.getFlowRateLpm())
                : "N/A";
        return String.format(
                Locale.US,
                "✅ FLOWMIND – FLOW RECOVERED (NORMAL)%n%n"
                        + "Status: NORMAL FLOW%n"
                        + "Flow Rate: %s%n"
                        + "Pulse Count: %d%n"
                        + "Device: ESP32%n"
                        + "Timestamp: %s",
                flowStr,
                reading.getPulsesPerSecond(),
                reading.getRecordedAt()
        );
    }

    public void resetGateway(String gatewayId) {
        states.remove(gatewayId);
    }
}
