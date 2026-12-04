package com.flowmind.backend.service;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.BlockageStatus;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Backend blockage classification service mirroring {@code com.flowmind.service.BlockageDetector}
 * (YF-S201 flow primary, HC-SR04 ultrasonic secondary, moving average + consecutive-reading hysteresis).
 */
@Service
public class BlockageClassificationService {

    public enum FlowCondition {
        NORMAL_FLOW("Normal flow"),
        REDUCED_FLOW("Reduced flow"),
        VERY_LOW_FLOW("Very low flow"),
        UNAVAILABLE("Flow unavailable");

        private final String label;

        FlowCondition(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public enum WaterLevelCondition {
        NORMAL_LEVEL("Normal level"),
        RISING_LEVEL("Rising level"),
        HIGH_LEVEL("High level"),
        UNAVAILABLE("Level unavailable");

        private final String label;

        WaterLevelCondition(String label) {
            this.label = label;
        }

        public String getLabel() {
            return label;
        }
    }

    public record ClassificationResult(
            BlockageStatus displayedStatus,
            String sensorHealth,
            Double flowRateLpm,
            String explanation
    ) {
    }

    private static final class GatewayDetectorState {
        final Deque<Double> flowWindow = new ArrayDeque<>();
        final Deque<Double> distanceWindow = new ArrayDeque<>();
        BlockageStatus displayedStatus = BlockageStatus.SENSOR_ERROR;
        BlockageStatus pendingStatus = null;
        int consecutiveCount = 0;
        boolean hasValidBaseline = false;
    }

    private final FlowmindProperties properties;
    private final Map<String, GatewayDetectorState> states = new ConcurrentHashMap<>();

    public BlockageClassificationService(FlowmindProperties properties) {
        this.properties = properties;
    }

    public ClassificationResult classifyReading(String gatewayId, Double distanceCm, int pulsesPerSecond) {
        FlowmindProperties.Detection cfg = properties.getDetection();
        GatewayDetectorState state = states.computeIfAbsent(gatewayId, k -> new GatewayDetectorState());

        synchronized (state) {
            boolean flowValid = pulsesPerSecond >= 0;
            boolean distValid = distanceCm != null
                    && !Double.isNaN(distanceCm)
                    && !Double.isInfinite(distanceCm)
                    && distanceCm >= 0.0
                    && distanceCm <= 500.0;

            Double rawFlowLpm = flowValid ? pulsesPerSecond / cfg.getCalibrationFactor() : null;

            if (!flowValid && !distValid) {
                state.flowWindow.clear();
                state.distanceWindow.clear();
                state.displayedStatus = BlockageStatus.SENSOR_ERROR;
                state.pendingStatus = null;
                state.consecutiveCount = 0;
                return new ClassificationResult(
                        BlockageStatus.SENSOR_ERROR,
                        "SENSORS_ERROR",
                        null,
                        "Both YF-S201 flow and HC-SR04 ultrasonic readings are invalid or missing."
                );
            }

            double filteredFlow = Double.NaN;
            if (flowValid) {
                filteredFlow = pushAndAverage(state.flowWindow, rawFlowLpm, cfg.getAveragingWindowSize());
            } else {
                state.flowWindow.clear();
            }

            double filteredDist = Double.NaN;
            if (distValid) {
                filteredDist = pushAndAverage(state.distanceWindow, distanceCm, cfg.getAveragingWindowSize());
            } else {
                state.distanceWindow.clear();
            }

            String sensorHealth;
            if (!flowValid) {
                sensorHealth = "PARTIAL_FLOW_UNAVAILABLE";
            } else if (!distValid) {
                sensorHealth = "PARTIAL_ULTRASONIC_UNAVAILABLE";
            } else {
                sensorHealth = "BOTH_VALID";
            }

            FlowCondition flowCond = classifyFlow(filteredFlow, cfg);
            WaterLevelCondition levelCond = classifyWaterLevel(filteredDist, cfg);
            BlockageStatus rawCategory = classify(flowCond, levelCond);

            if (rawCategory == BlockageStatus.SENSOR_ERROR) {
                state.displayedStatus = BlockageStatus.SENSOR_ERROR;
                state.pendingStatus = null;
                state.consecutiveCount = 0;
                return new ClassificationResult(
                        BlockageStatus.SENSOR_ERROR,
                        sensorHealth,
                        rawFlowLpm,
                        String.format(
                                "PARTIAL SENSOR DATA: Primary flow sensor (YF-S201) unavailable. Ultrasonic distance: %.1f cm.",
                                filteredDist
                        )
                );
            }

            if (rawCategory == state.pendingStatus) {
                state.consecutiveCount++;
            } else {
                state.pendingStatus = rawCategory;
                state.consecutiveCount = 1;
            }

            if (state.consecutiveCount >= cfg.getRequiredConsecutiveReadings()) {
                state.displayedStatus = state.pendingStatus;
                state.hasValidBaseline = true;
            }

            String explanation = buildExplanation(
                    state.displayedStatus, sensorHealth, flowCond, levelCond, filteredFlow, filteredDist, cfg
            );

            return new ClassificationResult(
                    state.displayedStatus,
                    sensorHealth,
                    rawFlowLpm,
                    explanation
            );
        }
    }

    private static FlowCondition classifyFlow(double flowLpm, FlowmindProperties.Detection cfg) {
        if (Double.isNaN(flowLpm) || Double.isInfinite(flowLpm) || flowLpm < 0.0) {
            return FlowCondition.UNAVAILABLE;
        }
        if (flowLpm >= cfg.getNormalFlowMinLpm()) {
            return FlowCondition.NORMAL_FLOW;
        }
        if (flowLpm > cfg.getVeryLowFlowMaxLpm()) {
            return FlowCondition.REDUCED_FLOW;
        }
        return FlowCondition.VERY_LOW_FLOW;
    }

    private static WaterLevelCondition classifyWaterLevel(double distanceCm, FlowmindProperties.Detection cfg) {
        if (Double.isNaN(distanceCm) || Double.isInfinite(distanceCm) || distanceCm < 0.0 || distanceCm > 500.0) {
            return WaterLevelCondition.UNAVAILABLE;
        }
        if (distanceCm > cfg.getNormalDistanceMinExclusiveCm()) {
            return WaterLevelCondition.NORMAL_LEVEL;
        }
        if (distanceCm > cfg.getHighDistanceMaxInclusiveCm()) {
            return WaterLevelCondition.RISING_LEVEL;
        }
        return WaterLevelCondition.HIGH_LEVEL;
    }

    private static BlockageStatus classify(FlowCondition flow, WaterLevelCondition level) {
        if (flow == FlowCondition.UNAVAILABLE) {
            return BlockageStatus.SENSOR_ERROR;
        }
        if (level == WaterLevelCondition.UNAVAILABLE) {
            return flow == FlowCondition.NORMAL_FLOW
                    ? BlockageStatus.NORMAL
                    : BlockageStatus.LOW_FLOW_WARNING;
        }
        return switch (flow) {
            case NORMAL_FLOW -> level == WaterLevelCondition.HIGH_LEVEL
                    ? BlockageStatus.WATER_LEVEL_WARNING
                    : BlockageStatus.NORMAL;
            case REDUCED_FLOW -> level == WaterLevelCondition.NORMAL_LEVEL
                    ? BlockageStatus.LOW_FLOW_WARNING
                    : BlockageStatus.POSSIBLE_BLOCKAGE;
            case VERY_LOW_FLOW -> level == WaterLevelCondition.NORMAL_LEVEL
                    ? BlockageStatus.LOW_FLOW_WARNING
                    : BlockageStatus.SEVERE_BLOCKAGE;
            case UNAVAILABLE -> BlockageStatus.SENSOR_ERROR;
        };
    }

    private static double pushAndAverage(Deque<Double> window, double value, int maxSize) {
        window.addLast(value);
        while (window.size() > maxSize) {
            window.removeFirst();
        }
        double sum = 0.0;
        for (double v : window) {
            sum += v;
        }
        return sum / window.size();
    }

    private static String buildExplanation(
            BlockageStatus status,
            String health,
            FlowCondition flowCond,
            WaterLevelCondition levelCond,
            double flowLpm,
            double distCm,
            FlowmindProperties.Detection cfg
    ) {
        if ("PARTIAL_ULTRASONIC_UNAVAILABLE".equals(health)) {
            if (status == BlockageStatus.SENSOR_ERROR) {
                return String.format(
                        "PARTIAL SENSOR DATA: Ultrasonic unavailable. Collecting primary flow baseline (%.2f L/min).",
                        flowLpm
                );
            }
            return String.format(
                    "PARTIAL SENSOR DATA: Ultrasonic secondary confirmation unavailable — %s based on primary flow (%.2f L/min, %s).",
                    status.getDisplayName(), flowLpm, flowCond.getLabel()
            );
        }

        return switch (status) {
            case NORMAL -> String.format(
                    "Primary flow %.2f L/min (%s) and ultrasonic level %.1f cm (%s) are within normal range.",
                    flowLpm, flowCond.getLabel(), distCm, levelCond.getLabel()
            );
            case LOW_FLOW_WARNING -> String.format(
                    "Primary flow %.2f L/min (%s) is below %.2f L/min while water level is normal (%.1f cm). Possible reduced supply or minor restriction.",
                    flowLpm, flowCond.getLabel(), cfg.getNormalFlowMinLpm(), distCm
            );
            case WATER_LEVEL_WARNING -> String.format(
                    "Ultrasonic level is high (%.1f cm <= %.1f cm) while primary flow remains normal (%.2f L/min). Monitor for downstream restriction.",
                    distCm, cfg.getHighDistanceMaxInclusiveCm(), flowLpm
            );
            case POSSIBLE_BLOCKAGE -> String.format(
                    "Reduced flow (%.2f L/min) confirmed by %s (%.1f cm). Possible blockage forming.",
                    flowLpm, levelCond.getLabel().toLowerCase(), distCm
            );
            case SEVERE_BLOCKAGE -> String.format(
                    "Very low flow (%.2f L/min) confirmed by %s (%.1f cm). Severe blockage likely.",
                    flowLpm, levelCond.getLabel().toLowerCase(), distCm
            );
            case SENSOR_ERROR -> String.format(
                    "Collecting initial stable baseline (flow: %.2f L/min, distance: %.1f cm).",
                    flowLpm, distCm
            );
        };
    }

    public void resetGateway(String gatewayId) {
        states.remove(gatewayId);
    }
}
