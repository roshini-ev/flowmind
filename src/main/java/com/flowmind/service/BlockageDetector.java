package com.flowmind.service;

import com.flowmind.model.BlockageStatus;
import com.flowmind.model.SensorData;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Classifies drainage blockage severity using the YF-S201 water flow sensor (L/min)
 * as the PRIMARY input and the HC-SR04 ultrasonic water-level sensor (cm) as
 * SECONDARY confirmation.
 *
 * <p>Uses a configurable moving-average filter plus consecutive-reading hysteresis
 * to prevent false alerts from single fluctuating readings.</p>
 */
public class BlockageDetector {

    /**
     * Configurable thresholds, calibration factor, and filtering parameters.
     */
    public record DetectionConfig(
            double calibrationFactor,
            double normalFlowMinLpm,
            double veryLowFlowMaxLpm,
            double normalDistanceMinExclusiveCm,
            double highDistanceMaxInclusiveCm,
            int averagingWindowSize,
            int requiredConsecutiveReadings
    ) {
        public DetectionConfig {
            if (calibrationFactor <= 0) {
                throw new IllegalArgumentException("calibrationFactor must be > 0");
            }
            if (veryLowFlowMaxLpm < 0 || normalFlowMinLpm <= veryLowFlowMaxLpm) {
                throw new IllegalArgumentException("Flow thresholds must satisfy 0 <= veryLowFlowMaxLpm < normalFlowMinLpm");
            }
            if (highDistanceMaxInclusiveCm < 0 || normalDistanceMinExclusiveCm <= highDistanceMaxInclusiveCm) {
                throw new IllegalArgumentException("Distance thresholds must satisfy 0 <= highDistanceMaxInclusiveCm < normalDistanceMinExclusiveCm");
            }
            if (averagingWindowSize < 1) {
                throw new IllegalArgumentException("averagingWindowSize must be >= 1");
            }
            if (requiredConsecutiveReadings < 1) {
                throw new IllegalArgumentException("requiredConsecutiveReadings must be >= 1");
            }
        }

        public static DetectionConfig defaults() {
            return new DetectionConfig(
                    SensorData.DEFAULT_YFS201_CALIBRATION_FACTOR,
                    1.50,
                    0.40,
                    20.0,
                    12.0,
                    3,
                    3
            );
        }
    }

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

    /**
     * Indicates whether both sensors are providing valid data.
     */
    public enum SensorHealth {
        BOTH_VALID("BOTH SENSORS VALID", "YF-S201 (Primary) + HC-SR04 (Secondary) active"),
        PARTIAL_ULTRASONIC_UNAVAILABLE("PARTIAL SENSOR DATA", "Ultrasonic secondary confirmation unavailable — classifying from primary flow only"),
        PARTIAL_FLOW_UNAVAILABLE("PARTIAL SENSOR DATA", "Primary flow sensor (YF-S201) unavailable — cannot confirm flow-based blockage"),
        SENSORS_ERROR("SENSOR ERROR", "Both flow and ultrasonic readings are invalid or missing");

        private final String label;
        private final String detail;

        SensorHealth(String label, String detail) {
            this.label = label;
            this.detail = detail;
        }

        public String getLabel() {
            return label;
        }

        public String getDetail() {
            return detail;
        }
    }

    public record DetectionResult(
            BlockageStatus displayedStatus,
            BlockageStatus rawCategory,
            SensorHealth sensorHealth,
            FlowCondition flowCondition,
            WaterLevelCondition waterLevelCondition,
            double filteredFlowLpm,
            double filteredDistanceCm,
            int consecutiveCount,
            int requiredCount,
            boolean statusChanged,
            BlockageStatus previousStatus,
            String explanation
    ) {
        public boolean isPendingTransition() {
            return rawCategory != BlockageStatus.SENSOR_ERROR
                    && displayedStatus != rawCategory
                    && consecutiveCount > 0
                    && consecutiveCount < requiredCount;
        }

        public boolean isPartialSensorData() {
            return sensorHealth == SensorHealth.PARTIAL_ULTRASONIC_UNAVAILABLE
                    || sensorHealth == SensorHealth.PARTIAL_FLOW_UNAVAILABLE;
        }
    }

    private final DetectionConfig config;
    private final Deque<Double> flowWindow = new ArrayDeque<>();
    private final Deque<Double> distanceWindow = new ArrayDeque<>();

    private BlockageStatus displayedStatus = BlockageStatus.SENSOR_ERROR;
    private BlockageStatus pendingStatus = null;
    private int consecutiveCount = 0;
    private boolean hasValidBaseline = false;

    public BlockageDetector() {
        this(DetectionConfig.defaults());
    }

    public BlockageDetector(DetectionConfig config) {
        this.config = Objects.requireNonNull(config, "config must not be null");
    }

    public DetectionConfig getConfig() {
        return config;
    }

    public static FlowCondition classifyFlow(double flowLpm, DetectionConfig config) {
        if (Double.isNaN(flowLpm) || Double.isInfinite(flowLpm) || flowLpm < 0.0) {
            return FlowCondition.UNAVAILABLE;
        }
        if (flowLpm >= config.normalFlowMinLpm()) {
            return FlowCondition.NORMAL_FLOW;
        }
        if (flowLpm > config.veryLowFlowMaxLpm()) {
            return FlowCondition.REDUCED_FLOW;
        }
        return FlowCondition.VERY_LOW_FLOW;
    }

    public static WaterLevelCondition classifyWaterLevel(double distanceCm, DetectionConfig config) {
        if (Double.isNaN(distanceCm)
                || Double.isInfinite(distanceCm)
                || distanceCm < 0.0
                || distanceCm > SensorData.MAX_VALID_DISTANCE_CM) {
            return WaterLevelCondition.UNAVAILABLE;
        }
        if (distanceCm > config.normalDistanceMinExclusiveCm()) {
            return WaterLevelCondition.NORMAL_LEVEL;
        }
        if (distanceCm > config.highDistanceMaxInclusiveCm()) {
            return WaterLevelCondition.RISING_LEVEL;
        }
        return WaterLevelCondition.HIGH_LEVEL;
    }

    /**
     * Combined classification with YF-S201 flow as primary input and HC-SR04 water level
     * as secondary confirmation.
     */
    public static BlockageStatus classify(FlowCondition flow, WaterLevelCondition level) {
        if (flow == FlowCondition.UNAVAILABLE) {
            return BlockageStatus.SENSOR_ERROR;
        }
        if (level == WaterLevelCondition.UNAVAILABLE) {
            // Ultrasonic secondary confirmation unavailable: evaluate primary flow only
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

    /**
     * Processes a single {@link SensorData} reading, updating moving averages and
     * enforcing consecutive-reading stability before changing displayed status.
     */
    public synchronized DetectionResult processReading(SensorData data) {
        BlockageStatus previous = displayedStatus;

        boolean flowValid = data != null && data.isFlowValid();
        boolean distValid = data != null && data.isDistanceValid();

        if (!flowValid && !distValid) {
            flowWindow.clear();
            distanceWindow.clear();
            displayedStatus = BlockageStatus.SENSOR_ERROR;
            pendingStatus = null;
            consecutiveCount = 0;
            boolean changed = hasValidBaseline && previous != BlockageStatus.SENSOR_ERROR;
            return new DetectionResult(
                    displayedStatus,
                    BlockageStatus.SENSOR_ERROR,
                    SensorHealth.SENSORS_ERROR,
                    FlowCondition.UNAVAILABLE,
                    WaterLevelCondition.UNAVAILABLE,
                    Double.NaN,
                    Double.NaN,
                    0,
                    config.requiredConsecutiveReadings(),
                    changed,
                    previous,
                    "Both YF-S201 flow and HC-SR04 ultrasonic readings are invalid or missing."
            );
        }

        double filteredFlow = Double.NaN;
        if (flowValid) {
            double rawLpm = data.flowRateLpm(config.calibrationFactor());
            filteredFlow = pushAndAverage(flowWindow, rawLpm, config.averagingWindowSize());
        } else {
            flowWindow.clear();
        }

        double filteredDist = Double.NaN;
        if (distValid) {
            filteredDist = pushAndAverage(distanceWindow, data.distanceCm(), config.averagingWindowSize());
        } else {
            distanceWindow.clear();
        }

        SensorHealth sensorHealth;
        if (!flowValid) {
            sensorHealth = SensorHealth.PARTIAL_FLOW_UNAVAILABLE;
        } else if (!distValid) {
            sensorHealth = SensorHealth.PARTIAL_ULTRASONIC_UNAVAILABLE;
        } else {
            sensorHealth = SensorHealth.BOTH_VALID;
        }

        FlowCondition flowCond = classifyFlow(filteredFlow, config);
        WaterLevelCondition levelCond = classifyWaterLevel(filteredDist, config);
        BlockageStatus rawCategory = classify(flowCond, levelCond);

        if (rawCategory == BlockageStatus.SENSOR_ERROR) {
            displayedStatus = BlockageStatus.SENSOR_ERROR;
            pendingStatus = null;
            consecutiveCount = 0;
            boolean changed = hasValidBaseline && previous != BlockageStatus.SENSOR_ERROR;
            String explanation = String.format(
                    "PARTIAL SENSOR DATA: Primary flow sensor (YF-S201) unavailable. Ultrasonic distance: %.1f cm.",
                    filteredDist
            );
            return new DetectionResult(
                    displayedStatus,
                    rawCategory,
                    sensorHealth,
                    flowCond,
                    levelCond,
                    filteredFlow,
                    filteredDist,
                    0,
                    config.requiredConsecutiveReadings(),
                    changed,
                    previous,
                    explanation
            );
        }

        if (rawCategory == pendingStatus) {
            consecutiveCount++;
        } else {
            pendingStatus = rawCategory;
            consecutiveCount = 1;
        }

        boolean changed = false;
        if (consecutiveCount >= config.requiredConsecutiveReadings()) {
            if (displayedStatus != pendingStatus) {
                displayedStatus = pendingStatus;
                changed = true;
            }
            hasValidBaseline = true;
        }

        int clampedCount = Math.min(consecutiveCount, config.requiredConsecutiveReadings());
        String explanation = buildExplanation(
                displayedStatus, sensorHealth, flowCond, levelCond, filteredFlow, filteredDist
        );

        return new DetectionResult(
                displayedStatus,
                rawCategory,
                sensorHealth,
                flowCond,
                levelCond,
                filteredFlow,
                filteredDist,
                clampedCount,
                config.requiredConsecutiveReadings(),
                changed,
                previous,
                explanation
        );
    }

    private double pushAndAverage(Deque<Double> window, double value, int maxSize) {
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

    private String buildExplanation(
            BlockageStatus status,
            SensorHealth health,
            FlowCondition flowCond,
            WaterLevelCondition levelCond,
            double flowLpm,
            double distCm
    ) {
        if (health == SensorHealth.PARTIAL_ULTRASONIC_UNAVAILABLE) {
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
                    flowLpm, flowCond.getLabel(), config.normalFlowMinLpm(), distCm
            );
            case WATER_LEVEL_WARNING -> String.format(
                    "Ultrasonic level is high (%.1f cm ≤ %.1f cm) while primary flow remains normal (%.2f L/min). Monitor for downstream restriction.",
                    distCm, config.highDistanceMaxInclusiveCm(), flowLpm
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

    public synchronized BlockageStatus getDisplayedStatus() {
        return displayedStatus;
    }

    public synchronized void reset() {
        flowWindow.clear();
        distanceWindow.clear();
        displayedStatus = BlockageStatus.SENSOR_ERROR;
        pendingStatus = null;
        consecutiveCount = 0;
        hasValidBaseline = false;
    }
}
