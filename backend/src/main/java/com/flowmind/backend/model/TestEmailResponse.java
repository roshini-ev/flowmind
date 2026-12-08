package com.flowmind.backend.model;

import java.time.Instant;

public record TestEmailResponse(
        boolean success,
        String message,
        String recipientEmail,
        Instant timestamp
) {
}
