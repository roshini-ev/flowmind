package com.flowmind.model;

/**
 * Represents the drainage blockage classification derived primarily from
 * YF-S201 water flow rate (L/min) with HC-SR04 ultrasonic water level as
 * secondary confirmation.
 */
public enum BlockageStatus {
    NORMAL(
            "NORMAL",
            "Water flow rate and water level are within normal operating thresholds.",
            "status-normal"
    ),
    LOW_FLOW_WARNING(
            "LOW FLOW WARNING",
            "Reduced or very low flow detected while water level remains normal. Possible reduced supply or minor restriction.",
            "status-warning"
    ),
    WATER_LEVEL_WARNING(
            "WATER-LEVEL WARNING",
            "Water level is high while flow rate remains normal. Monitor channel for downstream restriction.",
            "status-water-warning"
    ),
    POSSIBLE_BLOCKAGE(
            "POSSIBLE BLOCKAGE",
            "Reduced water flow combined with rising water level. Early blockage suspected; inspect channel.",
            "status-minor"
    ),
    SEVERE_BLOCKAGE(
            "SEVERE BLOCKAGE LIKELY",
            "Very low flow combined with high or rising water level. Severe blockage likely; immediate action required.",
            "status-severe"
    ),
    SENSOR_ERROR(
            "SENSOR ERROR",
            "Primary flow sensor data is invalid or unavailable. Check YF-S201 and HC-SR04 connections.",
            "status-error"
    );

    private final String displayName;
    private final String description;
    private final String cssClass;

    BlockageStatus(String displayName, String description, String cssClass) {
        this.displayName = displayName;
        this.description = description;
        this.cssClass = cssClass;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }

    public String getCssClass() {
        return cssClass;
    }
}
