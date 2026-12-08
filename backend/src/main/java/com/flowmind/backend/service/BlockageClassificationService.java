package com.flowmind.backend.service;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import org.springframework.stereotype.Service;

/**
 * Independent sensor-wise classification service for YF-S201 (pulse count per window)
 * and HC-SR04 (ultrasonic distance in cm), plus combined system status derivation.
 */
@Service
public class BlockageClassificationService {

    public enum SensorSeverity {
        NORMAL,
        MODERATE_BLOCKAGE,
        SEVERE_BLOCKAGE,
        UNCLASSIFIED,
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

    private final FlowmindProperties properties;

    public BlockageClassificationService(FlowmindProperties properties) {
        this.properties = properties;
    }

    public static SensorClassification classifyFlowSensor(Integer pulsesPerSecond) {
        if (pulsesPerSecond == null || pulsesPerSecond < 0) {
            return new SensorClassification(SensorSeverity.UNAVAILABLE, "SENSOR UNAVAILABLE");
        }
        if (pulsesPerSecond >= 4) {
            return new SensorClassification(SensorSeverity.NORMAL, "NORMAL FLOW");
        }
        if (pulsesPerSecond >= 1) {
            return new SensorClassification(SensorSeverity.MODERATE_BLOCKAGE, "POSSIBLE / MODERATE BLOCKAGE");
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
        if (distanceCm > 7.0) {
            return new SensorClassification(SensorSeverity.NORMAL, "NORMAL");
        }
        if (distanceCm >= 6.0) {
            return new SensorClassification(SensorSeverity.UNCLASSIFIED, "UNCLASSIFIED / REVIEW");
        }
        if (distanceCm >= 3.0) {
            return new SensorClassification(SensorSeverity.MODERATE_BLOCKAGE, "MODERATE BLOCKAGE");
        }
        return new SensorClassification(SensorSeverity.SEVERE_BLOCKAGE, "SEVERE BLOCKAGE");
    }

    public static BlockageStatus classifyCombinedStatus(Integer pulsesPerSecond, Double distanceCm) {
        if (pulsesPerSecond == null || pulsesPerSecond < 0) {
            return BlockageStatus.SENSOR_ERROR;
        }
        if (pulsesPerSecond == 0) {
            return BlockageStatus.SEVERE_BLOCKAGE;
        }
        if (pulsesPerSecond <= 3) {
            return BlockageStatus.POSSIBLE_BLOCKAGE;
        }
        if (pulsesPerSecond <= 7) {
            return BlockageStatus.NEEDS_CONFIRMATION;
        }
        // pulsesPerSecond > 7
        boolean distValid = distanceCm != null
                && !Double.isNaN(distanceCm)
                && !Double.isInfinite(distanceCm)
                && distanceCm >= 0.0
                && distanceCm <= 500.0;
        if (!distValid) {
            return BlockageStatus.NEEDS_CONFIRMATION;
        }
        if (distanceCm > 7.0) {
            return BlockageStatus.NORMAL;
        }
        if (distanceCm >= 6.0) {
            return BlockageStatus.REVIEW;
        }
        return BlockageStatus.NEEDS_CONFIRMATION;
    }

    public static BlockageStatus combineSystemStatus(SensorSeverity flow, SensorSeverity ultrasonic) {
        return systemStatusFromFlow(flow);
    }

    public static BlockageStatus systemStatusFromFlow(SensorSeverity flow) {
        return switch (flow) {
            case NORMAL -> BlockageStatus.NORMAL;
            case MODERATE_BLOCKAGE -> BlockageStatus.POSSIBLE_BLOCKAGE;
            case SEVERE_BLOCKAGE -> BlockageStatus.SEVERE_BLOCKAGE;
            case UNCLASSIFIED, UNAVAILABLE -> BlockageStatus.SENSOR_ERROR;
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

        BlockageStatus systemStatus = classifyCombinedStatus(pulsesPerSecond, distanceCm);
        String explanation = buildExplanation(
                systemStatus, flowClass, ultrasonicClass, pulsesPerSecond, rawFlowLpm, distanceCm
        );

        return new ClassificationResult(
                systemStatus,
                sensorHealth,
                rawFlowLpm,
                explanation,
                flowClass,
                ultrasonicClass
        );
    }

    private static String buildExplanation(
            BlockageStatus systemStatus,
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

        return String.format("%s | %s -> System: %s", flowPart, distPart, systemStatus.getDisplayName());
    }

    public void resetGateway(String gatewayId) {
        // Stateless per-reading classification; retained for API compatibility.
    }
}
