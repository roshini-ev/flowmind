package com.flowmind.backend.model;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;

public record IngestReadingRequest(
        @NotBlank(message = "gatewayId is required")
        @Size(max = 64, message = "gatewayId must be at most 64 characters")
        String gatewayId,

        @DecimalMin(value = "0.0", message = "distanceCm must be >= 0.0")
        @DecimalMax(value = "500.0", message = "distanceCm must be <= 500.0")
        Double distanceCm,

        @NotNull(message = "pulsesPerSecond is required")
        @Min(value = -1, message = "pulsesPerSecond must be >= -1")
        Integer pulsesPerSecond,

        @NotNull(message = "totalPulses is required")
        @Min(value = -1, message = "totalPulses must be >= -1")
        Long totalPulses,

        Instant timestamp,

        Boolean simulated,

        Boolean esp32Connected,

        @Size(max = 32, message = "comPort must be at most 32 characters")
        String comPort
) {
}
