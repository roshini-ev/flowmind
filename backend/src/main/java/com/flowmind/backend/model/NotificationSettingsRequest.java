package com.flowmind.backend.model;

public record NotificationSettingsRequest(
        String recipientEmail,
        Boolean enabled
) {
}
