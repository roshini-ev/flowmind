package com.flowmind.backend.service;

import com.flowmind.backend.config.FlowmindProperties;
import com.flowmind.backend.model.DashboardSnapshotResponse;
import com.flowmind.backend.model.GatewayHeartbeatRequest;
import com.flowmind.backend.model.GatewayStatusEntity;
import com.flowmind.backend.model.IngestReadingRequest;
import com.flowmind.backend.model.ReadingResponse;
import com.flowmind.backend.model.SensorReadingEntity;
import com.flowmind.backend.repository.GatewayStatusRepository;
import com.flowmind.backend.repository.SensorReadingRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

@Service
public class TelemetryService {

    private final SensorReadingRepository readingRepository;
    private final GatewayStatusRepository gatewayRepository;
    private final BlockageClassificationService classificationService;
    private final FlowmindProperties properties;
    private final BlockageAlertService alertService;

    public TelemetryService(
            SensorReadingRepository readingRepository,
            GatewayStatusRepository gatewayRepository,
            BlockageClassificationService classificationService,
            FlowmindProperties properties,
            BlockageAlertService alertService
    ) {
        this.readingRepository = readingRepository;
        this.gatewayRepository = gatewayRepository;
        this.classificationService = classificationService;
        this.properties = properties;
        this.alertService = alertService;
    }

    @Transactional
    public ReadingResponse ingestReading(IngestReadingRequest request) {
        Instant now = Instant.now();
        Instant recordedAt = request.timestamp() != null ? request.timestamp() : now;

        Double validDistance = request.distanceCm();
        if (validDistance != null && (Double.isNaN(validDistance) || Double.isInfinite(validDistance))) {
            validDistance = null;
        }

        var result = classificationService.classifyReading(
                request.gatewayId(),
                validDistance,
                request.pulsesPerSecond(),
                recordedAt
        );

        SensorReadingEntity entity = new SensorReadingEntity();
        entity.setGatewayId(request.gatewayId().trim());
        entity.setRecordedAt(recordedAt);
        entity.setDistanceCm(validDistance);
        entity.setPulsesPerSecond(request.pulsesPerSecond());
        entity.setTotalPulses(request.totalPulses());
        entity.setFlowRateLpm(result.flowRateLpm());
        entity.setBlockageStatus(result.displayedStatus());
        entity.setSensorHealth(result.sensorHealth());
        entity.setExplanation(result.explanation());
        entity.setSimulated(Boolean.TRUE.equals(request.simulated()));

        SensorReadingEntity saved = readingRepository.save(entity);

        GatewayStatusEntity gw = gatewayRepository.findById(entity.getGatewayId())
                .orElseGet(() -> {
                    GatewayStatusEntity created = new GatewayStatusEntity();
                    created.setGatewayId(entity.getGatewayId());
                    created.setReadingsCount(0L);
                    return created;
                });
        gw.setLastSeenAt(now);
        gw.setLastUploadAt(now);
        gw.setEsp32Connected(request.esp32Connected() == null || request.esp32Connected());
        if (request.comPort() != null && !request.comPort().isBlank()) {
            gw.setComPort(request.comPort().trim());
        }
        gw.setLastMessage("Receiving telemetry");
        gw.setReadingsCount(gw.getReadingsCount() + 1);
        gatewayRepository.save(gw);

        alertService.evaluateAndNotify(saved);

        return ReadingResponse.fromEntity(saved);
    }

    @Transactional
    public GatewayStatusEntity recordHeartbeat(GatewayHeartbeatRequest request) {
        Instant now = Instant.now();
        String gwId = request.gatewayId().trim();
        GatewayStatusEntity gw = gatewayRepository.findById(gwId)
                .orElseGet(() -> {
                    GatewayStatusEntity created = new GatewayStatusEntity();
                    created.setGatewayId(gwId);
                    created.setReadingsCount(0L);
                    return created;
                });
        gw.setLastSeenAt(now);
        gw.setEsp32Connected(request.esp32Connected());
        if (request.comPort() != null) {
            gw.setComPort(request.comPort().isBlank() ? null : request.comPort().trim());
        }
        if (request.message() != null && !request.message().isBlank()) {
            gw.setLastMessage(request.message().trim());
        }
        return gatewayRepository.save(gw);
    }

    @Transactional(readOnly = true)
    public DashboardSnapshotResponse getLatestSnapshot() {
        Optional<SensorReadingEntity> latestOpt = readingRepository.findTopByOrderByRecordedAtDescIdDesc();
        Optional<GatewayStatusEntity> gwOpt = gatewayRepository.findTopByOrderByLastSeenAtDesc();

        if (latestOpt.isEmpty() && gwOpt.isEmpty()) {
            return new DashboardSnapshotResponse(
                    false,
                    "OFFLINE",
                    false,
                    false,
                    null,
                    null,
                    null,
                    null,
                    null,
                    "Waiting for gateway telemetry...",
                    null,
                    null,
                    0,
                    BlockageClassificationService.REQUIRED_CONFIRMATION_SECONDS,
                    false
            );
        }

        Instant now = Instant.now();
        Instant lastSeen = gwOpt.map(GatewayStatusEntity::getLastSeenAt)
                .or(() -> latestOpt.map(SensorReadingEntity::getRecordedAt))
                .orElse(null);

        Instant lastUpload = gwOpt.map(GatewayStatusEntity::getLastUploadAt)
                .or(() -> latestOpt.map(SensorReadingEntity::getRecordedAt))
                .orElse(null);

        Long ageSec = lastSeen != null ? Math.max(0L, Duration.between(lastSeen, now).getSeconds()) : null;

        int staleSec = properties.getGateway().getStaleTimeoutSec();
        int offlineSec = properties.getGateway().getOfflineTimeoutSec();

        boolean gatewayOnline = ageSec != null && ageSec <= offlineSec;
        boolean esp32Connected = gatewayOnline && gwOpt.map(GatewayStatusEntity::isEsp32Connected).orElse(false);

        String freshnessState;
        if (latestOpt.isEmpty()) {
            freshnessState = gatewayOnline ? "NO_DATA" : "OFFLINE";
        } else if (latestOpt.get().isSimulated()) {
            freshnessState = gatewayOnline ? "SIMULATED" : "OFFLINE";
        } else if (ageSec == null || ageSec > offlineSec) {
            freshnessState = "OFFLINE";
        } else if (ageSec > staleSec) {
            freshnessState = "STALE";
        } else {
            freshnessState = "LIVE";
        }

        String effectiveGatewayId = gwOpt.map(GatewayStatusEntity::getGatewayId)
                .or(() -> latestOpt.map(SensorReadingEntity::getGatewayId))
                .orElse(null);
        var conf = classificationService.getConfirmationStatus(effectiveGatewayId);

        return new DashboardSnapshotResponse(
                latestOpt.isPresent(),
                freshnessState,
                gatewayOnline,
                esp32Connected,
                lastSeen,
                lastUpload,
                ageSec,
                effectiveGatewayId,
                gwOpt.map(GatewayStatusEntity::getComPort).orElse(null),
                gwOpt.map(GatewayStatusEntity::getLastMessage).orElse(null),
                latestOpt.map(ReadingResponse::fromEntity).orElse(null),
                conf != null ? conf.message() : null,
                conf != null ? conf.elapsedSeconds() : null,
                conf != null ? conf.requiredSeconds() : BlockageClassificationService.REQUIRED_CONFIRMATION_SECONDS,
                conf != null ? conf.confirmed() : null
        );
    }

    @Transactional(readOnly = true)
    public List<ReadingResponse> getHistory(int limit, Integer minutes) {
        int safeLimit = Math.max(1, Math.min(limit, 500));
        PageRequest page = PageRequest.of(0, safeLimit);

        List<SensorReadingEntity> entities;
        if (minutes != null && minutes > 0) {
            Instant since = Instant.now().minus(Duration.ofMinutes(minutes));
            entities = readingRepository.findByRecordedAtAfterOrderByRecordedAtDescIdDesc(since, page);
        } else {
            entities = readingRepository.findAllByOrderByRecordedAtDescIdDesc(page);
        }

        List<ReadingResponse> chronological = new java.util.ArrayList<>(
                entities.stream().map(ReadingResponse::fromEntity).toList()
        );
        Collections.reverse(chronological);
        return chronological;
    }
}
