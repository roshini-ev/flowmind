package com.flowmind.backend.model;

public enum BlockageStatus {
    NORMAL(
            "NORMAL",
            "Water flow rate and water level are within normal operating thresholds."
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
            "POSSIBLE BLOCKAGE",
            "Reduced water flow combined with rising water level. Early blockage suspected; inspect channel."
    ),
    SEVERE_BLOCKAGE(
            "SEVERE BLOCKAGE LIKELY",
            "Very low flow combined with high or rising water level. Severe blockage likely; immediate action required."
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
