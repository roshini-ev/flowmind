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
        String payload = """
                {"gatewayId":"gw-test","distanceCm":8.0,"pulsesPerSecond":8,"totalPulses":150,"comPort":"COM3"}
                """;

        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "test-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.flowStatus").value("NORMAL"))
                .andExpect(jsonPath("$.flowStatusLabel").value("NORMAL FLOW"))
                .andExpect(jsonPath("$.ultrasonicStatus").value("SEVERE_BLOCKAGE"))
                .andExpect(jsonPath("$.ultrasonicStatusLabel").value("SEVERE BLOCKAGE"))
                .andExpect(jsonPath("$.blockageStatus").value("NORMAL"));

        mockMvc.perform(get("/api/v1/readings/latest"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.hasData").value(true))
                .andExpect(jsonPath("$.freshnessState").value("LIVE"))
                .andExpect(jsonPath("$.gatewayOnline").value(true))
                .andExpect(jsonPath("$.esp32Connected").value(true))
                .andExpect(jsonPath("$.latestReading.blockageStatus").value("NORMAL"))
                .andExpect(jsonPath("$.latestReading.flowStatus").value("NORMAL"))
                .andExpect(jsonPath("$.latestReading.flowStatusLabel").value("NORMAL FLOW"))
                .andExpect(jsonPath("$.latestReading.ultrasonicStatus").value("SEVERE_BLOCKAGE"))
                .andExpect(jsonPath("$.latestReading.ultrasonicStatusLabel").value("SEVERE BLOCKAGE"))
                .andExpect(jsonPath("$.latestReading.flowRateLpm").value(closeTo(8.0 / 7.5, 0.01)));

        // Dashboard refresh (repeated GET /latest) does not reset held classification
        mockMvc.perform(get("/api/v1/readings/latest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latestReading.blockageStatus").value("NORMAL"));

        // Immediate safety override: 0 pulses escalates immediately to SEVERE_BLOCKAGE even within 10s
        String severePayload = """
                {"gatewayId":"gw-test","distanceCm":2.0,"pulsesPerSecond":0,"totalPulses":150,"comPort":"COM3"}
                """;
        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "test-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(severePayload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.blockageStatus").value("SEVERE_BLOCKAGE"))
                .andExpect(jsonPath("$.flowStatus").value("SEVERE_BLOCKAGE"));

        // Immediate normal reading within 10s must still report held SEVERE_BLOCKAGE on dashboard refresh
        mockMvc.perform(post("/api/v1/readings")
                        .header("X-API-Key", "test-secret-key")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.blockageStatus").value("SEVERE_BLOCKAGE"))
                .andExpect(jsonPath("$.flowStatus").value("NORMAL"));

        mockMvc.perform(get("/api/v1/readings/latest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.latestReading.blockageStatus").value("SEVERE_BLOCKAGE"))
                .andExpect(jsonPath("$.latestReading.flowStatus").value("NORMAL"));

        mockMvc.perform(get("/api/v1/readings/history?limit=10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].flowStatus").value("NORMAL"))
                .andExpect(jsonPath("$[1].blockageStatus").value("SEVERE_BLOCKAGE"))
                .andExpect(jsonPath("$[2].blockageStatus").value("SEVERE_BLOCKAGE"));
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
