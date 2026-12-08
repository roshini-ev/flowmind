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
 * Flow-primary blockage classification service with a minimum 10-second non-blocking
 * classification hold and immediate safety escalation to SEVERE_BLOCKAGE.
 */
@Service
public class BlockageClassificationService {

    public static final Duration MINIMUM_HOLD_DURATION = Duration.ofSeconds(10);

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

    public record ClassificationResult(
            BlockageStatus displayedStatus,
            String sensorHealth,
            Double flowRateLpm,
            String explanation,
            SensorClassification flowClassification,
            SensorClassification ultrasonicClassification
    ) {
    }

    private static final class GatewayClassificationState {
        BlockageStatus activeStatus = null;
        Instant holdStartedAt = null;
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
            case UNAVAILABLE -> BlockageStatus.SENSOR_ERROR;
        };
    }

    public ClassificationResult classifyReading(String gatewayId, Double distanceCm, int pulsesPerSecond) {
        SensorClassification flowClass = classifyFlowSensor(pulsesPerSecond);
        SensorClassification ultrasonicClass = classifyUltrasonicSensor(distanceCm);

        boolean flowValid = flowClass.severity() != SensorSeverity.UNAVAILABLE;
        boolean distValid = ultrasonicClass.severity() != SensorSeverity.UNAVAILABLE;

        Double rawFlowLpm = flowValid
                ? pulsesPerSecond / properties.getDetection().getCalibrationFactor()
                : null;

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
        Instant now = clock.instant();

        GatewayClassificationState state = states.computeIfAbsent(gatewayId, k -> new GatewayClassificationState());
        BlockageStatus activeStatus;
        boolean holdActive = false;

        synchronized (state) {
            if (state.activeStatus == null) {
                state.activeStatus = candidateStatus;
                state.holdStartedAt = now;
            } else if (candidateStatus == BlockageStatus.SENSOR_ERROR) {
                state.activeStatus = BlockageStatus.SENSOR_ERROR;
                state.holdStartedAt = now;
            } else if (candidateStatus == BlockageStatus.SEVERE_BLOCKAGE
                    && state.activeStatus != BlockageStatus.SEVERE_BLOCKAGE) {
                // Safety override: immediate escalation to SEVERE BLOCKAGE without waiting 10s
                state.activeStatus = BlockageStatus.SEVERE_BLOCKAGE;
                state.holdStartedAt = now;
            } else if (candidateStatus != state.activeStatus) {
                Duration elapsed = Duration.between(state.holdStartedAt, now);
                if (elapsed.compareTo(MINIMUM_HOLD_DURATION) >= 0) {
                    state.activeStatus = candidateStatus;
                    state.holdStartedAt = now;
                } else {
                    holdActive = true;
                }
            }
            activeStatus = state.activeStatus;
        }

        String explanation = buildExplanation(
                activeStatus, candidateStatus, holdActive, flowClass, ultrasonicClass, pulsesPerSecond, rawFlowLpm, distanceCm
        );

        return new ClassificationResult(
                activeStatus,
                sensorHealth,
                rawFlowLpm,
                explanation,
                flowClass,
                ultrasonicClass
        );
    }

    private static String buildExplanation(
            BlockageStatus activeStatus,
            BlockageStatus candidateStatus,
            boolean holdActive,
            SensorClassification flowClass,
            SensorClassification ultrasonicClass,
            int pulsesPerSecond,
            Double flowLpm,
            Double distanceCm
    ) {
        String flowPart = flowClass.severity() == SensorSeverity.UNAVAILABLE
                ? "YF-S201: unavailable"
                : String.format("YF-S201: %s (%d pulses, %.2f L/min)", flowClass.label(), pulsesPerSecond, flowLpm);

        String distPart = ultrasonicClass.severity() == SensorSeverity.UNAVAILABLE
                ? "HC-SR04: unavailable"
                : String.format("HC-SR04: %s (%.1f cm)", ultrasonicClass.label(), distanceCm);

        if (holdActive) {
            return String.format(
                    "%s | %s -> System: %s (10s hold active; latest flow: %s)",
                    flowPart, distPart, activeStatus.getDisplayName(), candidateStatus.getDisplayName()
            );
        }
        return String.format("%s | %s -> System: %s", flowPart, distPart, activeStatus.getDisplayName());
    }

    public void resetGateway(String gatewayId) {
        states.remove(gatewayId);
    }
}
