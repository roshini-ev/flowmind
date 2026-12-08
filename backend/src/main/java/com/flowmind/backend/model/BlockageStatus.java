package com.flowmind.backend.model;

public enum BlockageStatus {
    NORMAL(
            "NORMAL",
            "Water flow rate and ultrasonic clearance are within normal operating thresholds."
    ),
    REVIEW(
            "REVIEW",
            "Flow rate is normal (>7 pulses/s) while ultrasonic clearance is in the 6-7 cm review band."
    ),
    NEEDS_CONFIRMATION(
            "NEEDS CONFIRMATION",
            "Flow or ultrasonic reading requires secondary confirmation before classifying as normal or blocked."
    ),
    LOW_FLOW_WARNING(
            "LOW FLOW WARNING",
            "Reduced or very low flow detected while water level remains normal. Possible reduced supply or minor restriction."
    ),
    WATER_LEVEL_WARNING(
            "WATER-LEVEL WARNING",
            "Water level is high while flow rate remains normal. Monitor channel for downstream restriction."
    ),
    POSSIBLE_BLOCKAGE(
            "MODERATE BLOCKAGE",
            "Reduced water flow (1-3 pulses/s). Moderate blockage suspected; inspect channel."
    ),
    SEVERE_BLOCKAGE(
            "SEVERE BLOCKAGE",
            "Zero water flow (0 pulses/s). Severe blockage likely; immediate action required."
    ),
    SENSOR_ERROR(
            "SENSOR ERROR",
            "Primary flow sensor data is invalid or unavailable. Check YF-S201 and HC-SR04 connections."
    );

    private final String displayName;
    private final String description;

    BlockageStatus(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }
}
