package com.flowmind.backend;

import com.flowmind.backend.model.GatewayStatusEntity;
import com.flowmind.backend.repository.GatewayStatusRepository;
import com.flowmind.backend.repository.SensorReadingRepository;
import com.flowmind.backend.service.BlockageClassificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:flowmind_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "flowmind.gateway.api-key=test-secret-key",
        "flowmind.cors.allowed-origins=https://roshini-ev.github.io",
        "flowmind.gateway.stale-timeout-sec=10",
        "flowmind.gateway.offline-timeout-sec=20"
})
class TelemetryControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SensorReadingRepository readingRepository;

    @Autowired
    private GatewayStatusRepository gatewayRepository;

    @Autowired
    private BlockageClassificationService classificationService;

    @BeforeEach
    void cleanDb() {
        readingRepository.deleteAll();
        gatewayRepository.deleteAll();
        classificationService.resetGateway("gw-test");
    }

    @Test
    void healthEndpointReturnsUp() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.database").value("UP"));
    }

    @Test
    void rejectsIngestionWithoutValidApiKey() throws Exception {
        String body = """
                {"gatewayId":"gw-test","distanceCm":25.0,"pulsesPerSecond":14,"totalPulses":100}
                """;
        mockMvc.perform(post("/api/v1/readings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "wrong-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsInvalidSensorPayload() throws Exception {
        String invalidBody = """
                {"gatewayId":"gw-test","distanceCm":999.0,"pulsesPerSecond":-5,"totalPulses":100}
                """;
        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "test-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(invalidBody))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Validation failed"));
    }

    @Test
    void ingestsPersistsClassifiesAndServesLatestAndHistory() throws Exception {
        Instant t0 = Instant.now().minusSeconds(12);
        Instant t1 = t0.plusSeconds(1);

        String payload0 = String.format(
                "{\"gatewayId\":\"gw-test\",\"distanceCm\":3.0,\"pulsesPerSecond\":7,\"totalPulses\":150,\"timestamp\":\"%s\",\"comPort\":\"COM3\"}",
                t0
        );

        // First reading (7 pulses, 3 cm) -> immediately NORMAL FLOW (ultrasonic 3 cm never overrides)
        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "test-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload0))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.flowStatus").value("NORMAL"))
                .andExpect(jsonPath("$.flowStatusLabel").value("NORMAL FLOW"))
                .andExpect(jsonPath("$.ultrasonicStatusLabel").value("MONITORING ONLY"))
                .andExpect(jsonPath("$.blockageStatus").value("NORMAL"))
                .andExpect(jsonPath("$.blockageDisplayName").value("NORMAL FLOW"));

        mockMvc.perform(get("/api/v1/readings/latest"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.hasData").value(true))
                .andExpect(jsonPath("$.freshnessState").value("LIVE"))
                .andExpect(jsonPath("$.gatewayOnline").value(true))
                .andExpect(jsonPath("$.esp32Connected").value(true))
                .andExpect(jsonPath("$.latestReading.blockageStatus").value("NORMAL"))
                .andExpect(jsonPath("$.latestReading.blockageDisplayName").value("NORMAL FLOW"))
                .andExpect(jsonPath("$.latestReading.flowRateLpm").value(closeTo(7.0 / 7.5, 0.01)));

        // Immediate safety escalation: 0 pulses escalates immediately to SEVERE_BLOCKAGE
        String severePayload = String.format(
                "{\"gatewayId\":\"gw-test\",\"distanceCm\":15.0,\"pulsesPerSecond\":0,\"totalPulses\":150,\"timestamp\":\"%s\",\"comPort\":\"COM3\"}",
                t1
        );
        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "test-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(severePayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.blockageStatus").value("SEVERE_BLOCKAGE"))
                .andExpect(jsonPath("$.blockageDisplayName").value("SEVERE BLOCKAGE"))
                .andExpect(jsonPath("$.flowStatus").value("SEVERE_BLOCKAGE"));

        // Subsequent NORMAL reading within 10s must still be held at SEVERE_BLOCKAGE
        String normalDuringHold = String.format(
                "{\"gatewayId\":\"gw-test\",\"distanceCm\":15.0,\"pulsesPerSecond\":8,\"totalPulses\":158,\"timestamp\":\"%s\",\"comPort\":\"COM3\"}",
                t1.plusSeconds(2)
        );
        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "test-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(normalDuringHold))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.blockageStatus").value("SEVERE_BLOCKAGE"));

        mockMvc.perform(get("/api/v1/readings/history?limit=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)));
    }

    @Test
    void marksGatewayOfflineWhenLastSeenExceedsTimeout() throws Exception {
        String payload = """
                {"gatewayId":"gw-test","distanceCm":25.0,"pulsesPerSecond":15,"totalPulses":50}
                """;
        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "test-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated());

        GatewayStatusEntity gw = gatewayRepository.findById("gw-test").orElseThrow();
        gw.setLastSeenAt(Instant.now().minus(60, ChronoUnit.SECONDS));
        gatewayRepository.save(gw);

        mockMvc.perform(get("/api/v1/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasData").value(true))
                .andExpect(jsonPath("$.gatewayOnline").value(false))
                .andExpect(jsonPath("$.freshnessState").value("OFFLINE"));
    }

    @Test
    void allowsCorsFromConfiguredGithubPagesOrigin() throws Exception {
        mockMvc.perform(options("/api/v1/readings/latest")
                        .header("Origin", "https://roshini-ev.github.io")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://roshini-ev.github.io"));
    }
}
