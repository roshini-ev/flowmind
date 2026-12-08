package com.flowmind.backend.controller;

import com.flowmind.backend.model.DashboardSnapshotResponse;
import com.flowmind.backend.model.GatewayHeartbeatRequest;
import com.flowmind.backend.model.GatewayStatusEntity;
import com.flowmind.backend.model.IngestReadingRequest;
import com.flowmind.backend.model.ReadingResponse;
import com.flowmind.backend.service.TelemetryService;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
public class TelemetryController {

    private final TelemetryService telemetryService;
    private final JdbcTemplate jdbcTemplate;

    public TelemetryController(TelemetryService telemetryService, JdbcTemplate jdbcTemplate) {
        this.telemetryService = telemetryService;
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostMapping("/readings")
    public ResponseEntity<ReadingResponse> ingestReading(@Valid @RequestBody IngestReadingRequest request) {
        ReadingResponse saved = telemetryService.ingestReading(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PostMapping("/gateway/heartbeat")
    public ResponseEntity<Map<String, Object>> heartbeat(@Valid @RequestBody GatewayHeartbeatRequest request) {
        GatewayStatusEntity gw = telemetryService.recordHeartbeat(request);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("gatewayId", gw.getGatewayId());
        body.put("lastSeenAt", gw.getLastSeenAt());
        body.put("esp32Connected", gw.isEsp32Connected());
        body.put("comPort", gw.getComPort());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/readings/latest")
    public ResponseEntity<DashboardSnapshotResponse> getLatest() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(telemetryService.getLatestSnapshot());
    }

    @GetMapping("/readings/history")
    public ResponseEntity<List<ReadingResponse>> getHistory(
            @RequestParam(defaultValue = "60") int limit,
            @RequestParam(required = false) Integer minutes
    ) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(telemetryService.getHistory(limit, minutes));
    }

    @GetMapping("/status")
    public ResponseEntity<DashboardSnapshotResponse> getStatus() {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(telemetryService.getLatestSnapshot());
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> body = new LinkedHashMap<>();
        try {
            Integer ok = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            body.put("status", ok != null && ok == 1 ? "UP" : "DEGRADED");
            body.put("database", "UP");
            body.put("timestamp", Instant.now());
            return ResponseEntity.ok(body);
        } catch (Exception ex) {
            body.put("status", "DOWN");
            body.put("database", "DOWN");
            body.put("error", ex.getMessage());
            body.put("timestamp", Instant.now());
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
        }
    }
}
