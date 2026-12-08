package com.flowmind.backend.service;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Flow-only blockage classification service.
 * YF-S201 pulse count per measurement interval is 100% responsible for blockage classification:
 *   - > 3 pulses: NORMAL FLOW
 *   - 1-3 pulses (including 2-3): MODERATE BLOCKAGE
 *   - 0 pulses: SEVERE BLOCKAGE
 * Includes a non-blocking 10-second minimum display hold with immediate SEVERE escalation.
 * HC-SR04 ultrasonic sensor is monitoring-only and never participates in classification.
 */
@Service
public class BlockageClassificationService {

    public static final int MINIMUM_HOLD_SECONDS = 10;
    public static final Duration MINIMUM_HOLD_DURATION = Duration.ofSeconds(MINIMUM_HOLD_SECONDS);

    public enum SensorSeverity {
        NORMAL,
        MODERATE_BLOCKAGE,
        SEVERE_BLOCKAGE,
        UNAVAILABLE
    }

    public record SensorClassification(
            SensorSeverity severity,
            String label
    ) {
    }

    public record ConfirmationStatus(
            String message,
            int elapsedSeconds,
            int requiredSeconds,
            boolean confirmed
    ) {
    }

    public record ClassificationResult(
            BlockageStatus displayedStatus,
            String sensorHealth,
            Double flowRateLpm,
            String explanation,
            SensorClassification flowClassification,
            SensorClassification ultrasonicClassification,
            ConfirmationStatus confirmation
    ) {
    }

    private static final class GatewayClassificationState {
        BlockageStatus activeStatus = null;
        Instant holdStartedAt = null;
        ConfirmationStatus lastConfirmation = new ConfirmationStatus(
                "Waiting for flow sensor reading...", 0, MINIMUM_HOLD_SECONDS, false
        );
    }

    private final FlowmindProperties properties;
    private final Clock clock;
    private final Map<String, GatewayClassificationState> states = new ConcurrentHashMap<>();

    @Autowired
    public BlockageClassificationService(FlowmindProperties properties) {
        this(properties, Clock.systemUTC());
    }

    public BlockageClassificationService(FlowmindProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public static SensorClassification classifyFlowSensor(Integer pulsesPerSecond) {
        if (pulsesPerSecond == null || pulsesPerSecond < 0) {
            return new SensorClassification(SensorSeverity.UNAVAILABLE, "SENSOR UNAVAILABLE");
        }
        if (pulsesPerSecond > 3) {
            return new SensorClassification(SensorSeverity.NORMAL, "NORMAL FLOW");
        }
        if (pulsesPerSecond >= 1) {
            return new SensorClassification(SensorSeverity.MODERATE_BLOCKAGE, "MODERATE BLOCKAGE");
        }
        return new SensorClassification(SensorSeverity.SEVERE_BLOCKAGE, "SEVERE BLOCKAGE");
    }

    /**
     * Ultrasonic sensor is monitoring-only; returns MONITORING label without blockage classification.
     */
    public static SensorClassification classifyUltrasonicSensor(Double distanceCm) {
        if (distanceCm == null
                || Double.isNaN(distanceCm)
                || Double.isInfinite(distanceCm)
                || distanceCm < 0.0
                || distanceCm > 500.0) {
            return new SensorClassification(SensorSeverity.UNAVAILABLE, "SENSOR UNAVAILABLE");
        }
        return new SensorClassification(SensorSeverity.NORMAL, "MONITORING ONLY");
    }

    public static BlockageStatus systemStatusFromFlow(SensorSeverity flow) {
        return switch (flow) {
            case NORMAL -> BlockageStatus.NORMAL;
            case MODERATE_BLOCKAGE -> BlockageStatus.POSSIBLE_BLOCKAGE;
            case SEVERE_BLOCKAGE -> BlockageStatus.SEVERE_BLOCKAGE;
            case UNAVAILABLE -> BlockageStatus.SENSOR_ERROR;
        };
    }

    public ClassificationResult classifyReading(String gatewayId, Double distanceCm, int pulsesPerSecond) {
        return classifyReading(gatewayId, distanceCm, pulsesPerSecond, clock.instant());
    }

    public ClassificationResult classifyReading(
            String gatewayId,
            Double distanceCm,
            int pulsesPerSecond,
            Instant readingTimestamp
    ) {
        double cal = properties.getDetection().getCalibrationFactor();
        Double rawFlowLpm = (pulsesPerSecond >= 0 && cal > 0.0) ? pulsesPerSecond / cal : null;

        SensorClassification flowClass = classifyFlowSensor(pulsesPerSecond);
        SensorClassification ultrasonicClass = classifyUltrasonicSensor(distanceCm);

        boolean flowValid = flowClass.severity() != SensorSeverity.UNAVAILABLE;
        boolean distValid = ultrasonicClass.severity() != SensorSeverity.UNAVAILABLE;

        String sensorHealth;
        if (!flowValid && !distValid) {
            sensorHealth = "SENSORS_ERROR";
        } else if (!flowValid) {
            sensorHealth = "PARTIAL_FLOW_UNAVAILABLE";
        } else if (!distValid) {
            sensorHealth = "PARTIAL_ULTRASONIC_UNAVAILABLE";
        } else {
            sensorHealth = "BOTH_VALID";
        }

        BlockageStatus candidateStatus = systemStatusFromFlow(flowClass.severity());
        Instant now = readingTimestamp != null ? readingTimestamp : clock.instant();

        GatewayClassificationState state = states.computeIfAbsent(gatewayId, k -> new GatewayClassificationState());
        BlockageStatus activeStatus;
        ConfirmationStatus confirmation;
        boolean holdActive = false;

        synchronized (state) {
            if (!flowValid) {
                state.activeStatus = BlockageStatus.SENSOR_ERROR;
                state.holdStartedAt = now;
                state.lastConfirmation = new ConfirmationStatus(
                        "FLOW SENSOR UNAVAILABLE", 0, MINIMUM_HOLD_SECONDS, false
                );
            } else if (state.activeStatus == null || state.activeStatus == BlockageStatus.SENSOR_ERROR) {
                state.activeStatus = candidateStatus;
                state.holdStartedAt = now;
                state.lastConfirmation = new ConfirmationStatus(
                        state.activeStatus.getDisplayName() + " – active",
                        MINIMUM_HOLD_SECONDS,
                        MINIMUM_HOLD_SECONDS,
                        true
                );
            } else if (candidateStatus == BlockageStatus.SEVERE_BLOCKAGE
                    && state.activeStatus != BlockageStatus.SEVERE_BLOCKAGE) {
                // Immediate safety escalation to SEVERE BLOCKAGE
                state.activeStatus = BlockageStatus.SEVERE_BLOCKAGE;
                state.holdStartedAt = now;
                state.lastConfirmation = new ConfirmationStatus(
                        "SEVERE BLOCKAGE – immediate safety escalation",
                        MINIMUM_HOLD_SECONDS,
                        MINIMUM_HOLD_SECONDS,
                        true
                );
            } else if (candidateStatus != state.activeStatus) {
                long elapsedSec = Math.max(0L, Duration.between(state.holdStartedAt, now).getSeconds());
                if (elapsedSec >= MINIMUM_HOLD_SECONDS) {
                    state.activeStatus = candidateStatus;
                    state.holdStartedAt = now;
                    state.lastConfirmation = new ConfirmationStatus(
                            state.activeStatus.getDisplayName() + " – updated after 10s hold",
                            MINIMUM_HOLD_SECONDS,
                            MINIMUM_HOLD_SECONDS,
                            true
                    );
                } else {
                    holdActive = true;
                    state.lastConfirmation = new ConfirmationStatus(
                            String.format("%s – 10s hold active (%d/%ds)",
                                    state.activeStatus.getDisplayName(), elapsedSec, MINIMUM_HOLD_SECONDS),
                            (int) elapsedSec,
                            MINIMUM_HOLD_SECONDS,
                            false
                    );
                }
            } else {
                long elapsedSec = Math.min(MINIMUM_HOLD_SECONDS,
                        Math.max(0L, Duration.between(state.holdStartedAt, now).getSeconds()));
                state.lastConfirmation = new ConfirmationStatus(
                        state.activeStatus.getDisplayName() + " – confirmed by flow sensor",
                        (int) elapsedSec,
                        MINIMUM_HOLD_SECONDS,
                        true
                );
            }
            activeStatus = state.activeStatus;
            confirmation = state.lastConfirmation;
        }

        String explanation = buildExplanation(
                activeStatus, holdActive, flowClass, pulsesPerSecond, rawFlowLpm, distanceCm
        );

        return new ClassificationResult(
                activeStatus,
                sensorHealth,
                rawFlowLpm,
                explanation,
                flowClass,
                ultrasonicClass,
                confirmation
        );
    }

    public ConfirmationStatus getConfirmationStatus(String gatewayId) {
        if (gatewayId == null) {
            return null;
        }
        GatewayClassificationState state = states.get(gatewayId);
        if (state == null) {
            return null;
        }
        synchronized (state) {
            return state.lastConfirmation;
        }
    }

    private static String buildExplanation(
            BlockageStatus activeStatus,
            boolean holdActive,
            SensorClassification flowClass,
            int pulsesPerSecond,
            Double flowLpm,
            Double distanceCm
    ) {
        String base = switch (activeStatus) {
            case NORMAL, REVIEW, WATER_LEVEL_WARNING -> "NORMAL FLOW – Confirmed by flow sensor.";
            case POSSIBLE_BLOCKAGE, NEEDS_CONFIRMATION, LOW_FLOW_WARNING ->
                    "MODERATE BLOCKAGE – Moderate flow restriction detected by flow sensor.";
            case SEVERE_BLOCKAGE -> "SEVERE BLOCKAGE – Zero pulses detected by flow sensor.";
            case SENSOR_ERROR -> "SENSOR ERROR – Flow sensor reading unavailable.";
        };
        if (flowClass.severity() == SensorSeverity.UNAVAILABLE) {
            return base;
        }
        String distNote = (distanceCm != null && distanceCm >= 0.0 && distanceCm <= 500.0)
                ? String.format(" | Ultrasonic (monitoring): %.1f cm", distanceCm)
                : "";
        String holdNote = holdActive ? " [10s hold active]" : "";
        return String.format("%s (%d pulses, %.2f L/min)%s%s", base, pulsesPerSecond, flowLpm, holdNote, distNote);
    }

    public void resetGateway(String gatewayId) {
        states.remove(gatewayId);
    }
}
