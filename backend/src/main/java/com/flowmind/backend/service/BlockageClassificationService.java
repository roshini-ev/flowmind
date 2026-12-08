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
 * Flow-rate (L/min) primary blockage classification service with continuous 10-second
 * confirmation and minimum 10-second confirmed display duration.
 * Main system status depends exclusively on YF-S201 flowRateLpm; HC-SR04 is secondary only.
 */
@Service
public class BlockageClassificationService {

    public static final int REQUIRED_CONFIRMATION_SECONDS = 10;
    public static final double NORMAL_FLOW_MIN_EXCLUSIVE_LPM = 0.90;
    public static final double MODERATE_FLOW_MAX_EXCLUSIVE_LPM = 0.80;

    public enum SensorSeverity {
        NORMAL,
        REVIEW,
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
        BlockageStatus confirmedStatus = BlockageStatus.SENSOR_ERROR;
        boolean hasConfirmedOnce = false;
        Instant confirmedAt = null;
        BlockageStatus candidateStatus = null;
        Instant confirmStartedAt = null;
        ConfirmationStatus lastConfirmation = new ConfirmationStatus(
                "Waiting for 10s continuous flow confirmation...", 0, REQUIRED_CONFIRMATION_SECONDS, false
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

    public static SensorClassification classifyFlowRateLpm(Double flowRateLpm) {
        if (flowRateLpm == null
                || Double.isNaN(flowRateLpm)
                || Double.isInfinite(flowRateLpm)
                || flowRateLpm < 0.0) {
            return new SensorClassification(SensorSeverity.UNAVAILABLE, "SENSOR UNAVAILABLE");
        }
        if (flowRateLpm > NORMAL_FLOW_MIN_EXCLUSIVE_LPM) {
            return new SensorClassification(SensorSeverity.NORMAL, "NORMAL FLOW");
        }
        if (flowRateLpm >= MODERATE_FLOW_MAX_EXCLUSIVE_LPM) {
            return new SensorClassification(SensorSeverity.REVIEW, "REVIEW / HOLD");
        }
        if (flowRateLpm > 0.0) {
            return new SensorClassification(SensorSeverity.MODERATE_BLOCKAGE, "MODERATE BLOCKAGE");
        }
        return new SensorClassification(SensorSeverity.SEVERE_BLOCKAGE, "SEVERE BLOCKAGE");
    }

    /**
     * Convenience helper using default calibration factor (7.5) for ReadingResponse mapping.
     */
    public static SensorClassification classifyFlowSensor(Integer pulsesPerSecond) {
        if (pulsesPerSecond == null || pulsesPerSecond < 0) {
            return classifyFlowRateLpm(null);
        }
        return classifyFlowRateLpm(pulsesPerSecond / 7.5);
    }

    public static SensorClassification classifyUltrasonicSensor(Double distanceCm) {
        if (distanceCm == null
                || Double.isNaN(distanceCm)
                || Double.isInfinite(distanceCm)
                || distanceCm < 0.0
                || distanceCm > 500.0) {
            return new SensorClassification(SensorSeverity.UNAVAILABLE, "SENSOR UNAVAILABLE");
        }
        if (distanceCm < 4.0) {
            return new SensorClassification(SensorSeverity.NORMAL, "NORMAL");
        }
        if (distanceCm <= 7.0) {
            return new SensorClassification(SensorSeverity.MODERATE_BLOCKAGE, "MODERATE BLOCKAGE");
        }
        return new SensorClassification(SensorSeverity.SEVERE_BLOCKAGE, "SEVERE BLOCKAGE");
    }

    public static BlockageStatus systemStatusFromFlow(SensorSeverity flow) {
        return switch (flow) {
            case NORMAL -> BlockageStatus.NORMAL;
            case MODERATE_BLOCKAGE -> BlockageStatus.POSSIBLE_BLOCKAGE;
            case SEVERE_BLOCKAGE -> BlockageStatus.SEVERE_BLOCKAGE;
            case REVIEW, UNAVAILABLE -> BlockageStatus.SENSOR_ERROR;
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

        SensorClassification flowClass = classifyFlowRateLpm(rawFlowLpm);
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

        Instant timestamp = readingTimestamp != null ? readingTimestamp : clock.instant();
        GatewayClassificationState state = states.computeIfAbsent(gatewayId, k -> new GatewayClassificationState());

        BlockageStatus activeConfirmedStatus;
        ConfirmationStatus confirmation;

        synchronized (state) {
            if (!flowValid) {
                state.candidateStatus = null;
                state.confirmStartedAt = null;
                state.lastConfirmation = new ConfirmationStatus(
                        "FLOW SENSOR UNAVAILABLE – confirmation suspended",
                        0,
                        REQUIRED_CONFIRMATION_SECONDS,
                        false
                );
            } else if (flowClass.severity() == SensorSeverity.REVIEW) {
                // 0.80 - 0.90 L/min: hold previous confirmed status; do not treat as zero or new blockage
                state.candidateStatus = null;
                state.confirmStartedAt = null;
                state.lastConfirmation = new ConfirmationStatus(
                        "REVIEW (0.80–0.90 L/min) – holding previous confirmed status",
                        0,
                        REQUIRED_CONFIRMATION_SECONDS,
                        state.hasConfirmedOnce
                );
            } else {
                BlockageStatus candidate = systemStatusFromFlow(flowClass.severity());
                if (state.hasConfirmedOnce && candidate == state.confirmedStatus) {
                    state.candidateStatus = candidate;
                    state.confirmStartedAt = timestamp;
                    state.lastConfirmation = new ConfirmationStatus(
                            flowClass.label() + " – confirmed",
                            REQUIRED_CONFIRMATION_SECONDS,
                            REQUIRED_CONFIRMATION_SECONDS,
                            true
                    );
                } else if (candidate != state.candidateStatus || state.confirmStartedAt == null) {
                    state.candidateStatus = candidate;
                    state.confirmStartedAt = timestamp;
                    state.lastConfirmation = new ConfirmationStatus(
                            flowClass.label() + " – confirming (0/" + REQUIRED_CONFIRMATION_SECONDS + " seconds)",
                            0,
                            REQUIRED_CONFIRMATION_SECONDS,
                            false
                    );
                } else {
                    long elapsedSec = Math.max(0L, Duration.between(state.confirmStartedAt, timestamp).getSeconds());
                    if (elapsedSec >= REQUIRED_CONFIRMATION_SECONDS) {
                        long displayElapsed = state.confirmedAt != null
                                ? Math.max(0L, Duration.between(state.confirmedAt, timestamp).getSeconds())
                                : REQUIRED_CONFIRMATION_SECONDS;
                        if (displayElapsed >= REQUIRED_CONFIRMATION_SECONDS) {
                            state.confirmedStatus = candidate;
                            state.hasConfirmedOnce = true;
                            state.confirmedAt = timestamp;
                            state.lastConfirmation = new ConfirmationStatus(
                                    flowClass.label() + " – confirmed",
                                    REQUIRED_CONFIRMATION_SECONDS,
                                    REQUIRED_CONFIRMATION_SECONDS,
                                    true
                            );
                        } else {
                            // Queued until minimum 10s display period for previous confirmed status finishes
                            state.lastConfirmation = new ConfirmationStatus(
                                    flowClass.label() + " – confirmed, queued for display hold",
                                    REQUIRED_CONFIRMATION_SECONDS,
                                    REQUIRED_CONFIRMATION_SECONDS,
                                    false
                            );
                        }
                    } else {
                        int capped = (int) Math.min(elapsedSec, REQUIRED_CONFIRMATION_SECONDS);
                        state.lastConfirmation = new ConfirmationStatus(
                                String.format("%s – confirming (%d/%d seconds)",
                                        flowClass.label(), capped, REQUIRED_CONFIRMATION_SECONDS),
                                capped,
                                REQUIRED_CONFIRMATION_SECONDS,
                                false
                        );
                    }
                }
            }
            activeConfirmedStatus = state.confirmedStatus;
            confirmation = state.lastConfirmation;
        }

        String explanation = buildExplanation(
                activeConfirmedStatus, confirmation, flowClass, ultrasonicClass, pulsesPerSecond, rawFlowLpm, distanceCm
        );

        return new ClassificationResult(
                activeConfirmedStatus,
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
            BlockageStatus confirmedStatus,
            ConfirmationStatus confirmation,
            SensorClassification flowClass,
            SensorClassification ultrasonicClass,
            int pulsesPerSecond,
            Double flowLpm,
            Double distanceCm
    ) {
        String flowPart = flowClass.severity() == SensorSeverity.UNAVAILABLE
                ? "YF-S201: unavailable"
                : String.format("YF-S201: %s (%.2f L/min, %d pulses)", flowClass.label(), flowLpm, pulsesPerSecond);

        String distPart = ultrasonicClass.severity() == SensorSeverity.UNAVAILABLE
                ? "HC-SR04: unavailable"
                : String.format("HC-SR04: %s (%.1f cm)", ultrasonicClass.label(), distanceCm);

        return String.format("%s | %s | Confirmed: %s (%s)",
                flowPart, distPart, confirmedStatus.getDisplayName(), confirmation.message());
    }

    public void resetGateway(String gatewayId) {
        states.remove(gatewayId);
    }
}
