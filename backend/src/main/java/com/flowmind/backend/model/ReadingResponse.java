package com.flowmind.backend.model;

import com.flowmind.backend.service.BlockageClassificationService;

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
        boolean simulated,
        String flowStatus,
        String flowStatusLabel,
        String ultrasonicStatus,
        String ultrasonicStatusLabel
) {
    public static ReadingResponse fromEntity(SensorReadingEntity entity) {
        var flowClass = entity.getFlowRateLpm() != null
                ? BlockageClassificationService.classifyFlowRateLpm(entity.getFlowRateLpm())
                : BlockageClassificationService.classifyFlowSensor(entity.getPulsesPerSecond());
        var ultrasonicClass = BlockageClassificationService.classifyUltrasonicSensor(entity.getDistanceCm());
        BlockageStatus systemStatus = entity.getBlockageStatus();

        return new ReadingResponse(
                entity.getId(),
                entity.getRecordedAt(),
                entity.getGatewayId(),
                entity.getDistanceCm(),
                entity.getPulsesPerSecond(),
                entity.getTotalPulses(),
                entity.getFlowRateLpm(),
                systemStatus,
                systemStatus.getDisplayName(),
                systemStatus.getDescription(),
                entity.getSensorHealth(),
                entity.getExplanation(),
                entity.isSimulated(),
                flowClass.severity().name(),
                flowClass.label(),
                ultrasonicClass.severity().name(),
                ultrasonicClass.label()
        );
    }
}
