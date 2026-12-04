package com.flowmind.backend.model;

import java.time.Instant;

public record ReadingResponse(
        Long id,
        Instant recordedAt,
        String gatewayId,
        Double distanceCm,
        Integer pulsesPerSecond,
        Long totalPulses,
        Double flowRateLpm,
        BlockageStatus blockageStatus,
        String blockageDisplayName,
        String blockageDescription,
        String sensorHealth,
        String explanation,
        boolean simulated
) {
    public static ReadingResponse fromEntity(SensorReadingEntity entity) {
        return new ReadingResponse(
                entity.getId(),
                entity.getRecordedAt(),
                entity.getGatewayId(),
                entity.getDistanceCm(),
                entity.getPulsesPerSecond(),
                entity.getTotalPulses(),
                entity.getFlowRateLpm(),
                entity.getBlockageStatus(),
                entity.getBlockageStatus().getDisplayName(),
                entity.getBlockageStatus().getDescription(),
                entity.getSensorHealth(),
                entity.getExplanation(),
                entity.isSimulated()
        );
    }
}
