package com.flowmind.backend.controller;

import com.flowmind.backend.service.TelegramNotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/notifications")
public class NotificationController {

    public record NotificationConfigRequest(
            Boolean enabled,
            Boolean notifyOnRecovery,
            Boolean notifyOnModerate
    ) {
    }

    private final TelegramNotificationService telegramService;

    public NotificationController(TelegramNotificationService telegramService) {
        this.telegramService = telegramService;
    }

    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> getStatus() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("enabled", telegramService.isEnabled());
        body.put("configured", telegramService.isConfigured());
        body.put("notifyOnRecovery", telegramService.isNotifyOnRecovery());
        body.put("notifyOnModerate", telegramService.isNotifyOnModerate());
        return ResponseEntity.ok(body);
    }

    @PostMapping("/config")
    public ResponseEntity<Map<String, Object>> updateConfig(@RequestBody NotificationConfigRequest request) {
        if (request != null) {
            telegramService.updateSettings(request.enabled(), request.notifyOnRecovery(), request.notifyOnModerate());
        }
        return getStatus();
    }

    @PostMapping("/test")
    public ResponseEntity<Map<String, Object>> sendTest() {
        var result = telegramService.sendTestMessage();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("delivered", result.delivered());
        body.put("httpStatus", result.httpStatus());
        body.put("message", result.detail());
        return ResponseEntity.ok(body);
    }
}
