package com.flowmind.backend.model;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record GatewayHeartbeatRequest(
        @NotBlank(message = "gatewayId is required")
        @Size(max = 64)
        String gatewayId,

        boolean esp32Connected,

        @Size(max = 32)
        String comPort,

        @Size(max = 255)
        String message
) {
}
