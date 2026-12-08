package com.flowmind.backend.model;

public enum BlockageStatus {
    NORMAL(
            "NORMAL FLOW",
            "NORMAL FLOW – Confirmed by flow sensor."
    ),
    REVIEW(
            "NORMAL FLOW",
            "NORMAL FLOW – Confirmed by flow sensor."
    ),
    NEEDS_CONFIRMATION(
            "MODERATE BLOCKAGE",
            "MODERATE BLOCKAGE – Moderate flow restriction detected by flow sensor."
    ),
    LOW_FLOW_WARNING(
            "MODERATE BLOCKAGE",
            "MODERATE BLOCKAGE – Moderate flow restriction detected by flow sensor."
    ),
    WATER_LEVEL_WARNING(
            "NORMAL FLOW",
            "NORMAL FLOW – Confirmed by flow sensor."
    ),
    POSSIBLE_BLOCKAGE(
            "MODERATE BLOCKAGE",
            "MODERATE BLOCKAGE – Moderate flow restriction detected by flow sensor."
    ),
    SEVERE_BLOCKAGE(
            "SEVERE BLOCKAGE",
            "SEVERE BLOCKAGE – Zero pulses detected by flow sensor."
    ),
    SENSOR_ERROR(
            "SENSOR ERROR",
            "Primary flow sensor data is invalid or unavailable. Check YF-S201 connection."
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
