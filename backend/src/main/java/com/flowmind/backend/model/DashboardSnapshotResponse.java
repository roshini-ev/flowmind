package com.flowmind.backend.model;

import java.time.Instant;

public record DashboardSnapshotResponse(
        boolean hasData,
        String freshnessState,
        boolean gatewayOnline,
        boolean esp32Connected,
        Instant gatewayLastSeenAt,
        Instant lastUploadAt,
        Long dataAgeSeconds,
        String gatewayId,
        String comPort,
        String gatewayMessage,
        ReadingResponse latestReading,
        String confirmationMessage,
        Integer confirmationElapsedSeconds,
        Integer confirmationRequiredSeconds,
        Boolean confirmationConfirmed
) {
}
