package com.flowmind.backend.model;

import java.time.Instant;

public record NotificationSettingsResponse(
        boolean configured,
        String recipientEmail,
        String maskedEmail,
        boolean enabled,
        boolean mailProviderConfigured,
        Instant createdAt,
        Instant updatedAt
) {
    public static String maskEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        int at = email.indexOf('@');
        if (at <= 0) {
            return email;
        }
        String local = email.substring(0, at);
        String domain = email.substring(at);
        if (local.length() == 1) {
            return local.charAt(0) + "***" + domain;
        }
        if (local.length() == 2) {
            return local.charAt(0) + "***" + domain;
        }
        return local.charAt(0) + "***" + local.charAt(local.length() - 1) + domain;
    }
}
