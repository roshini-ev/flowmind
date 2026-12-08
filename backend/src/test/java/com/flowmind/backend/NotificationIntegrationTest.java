package com.flowmind.backend;

import com.flowmind.backend.repository.GatewayStatusRepository;
import com.flowmind.backend.repository.NotificationAlertStateRepository;
import com.flowmind.backend.repository.NotificationSettingsRepository;
import com.flowmind.backend.repository.SensorReadingRepository;
import com.flowmind.backend.service.BlockageClassificationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:flowmind_notif_test;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.mail.host=smtp.test.local",
        "spring.mail.port=587",
        "spring.mail.username=noreply@flowmind.test",
        "flowmind.gateway.api-key=test-secret-key",
        "flowmind.cors.allowed-origins=https://roshini-ev.github.io",
        "flowmind.notifications.cooldown-seconds=0"
})
class NotificationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SensorReadingRepository readingRepository;

    @Autowired
    private GatewayStatusRepository gatewayRepository;

    @Autowired
    private NotificationSettingsRepository settingsRepository;

    @Autowired
    private NotificationAlertStateRepository alertStateRepository;

    @Autowired
    private BlockageClassificationService classificationService;

    @MockitoBean
    private JavaMailSender mailSender;

    @BeforeEach
    void setUp() {
        reset(mailSender);
        readingRepository.deleteAll();
        gatewayRepository.deleteAll();
        settingsRepository.deleteAll();
        alertStateRepository.deleteAll();
        classificationService.resetGateway("gw-notif");
    }

    @Test
    void settingsLifecycleValidationAndCorsPut() throws Exception {
        mockMvc.perform(get("/api/v1/notifications/settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(false))
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(put("/api/v1/notifications/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"recipientEmail":"not-an-email","enabled":true}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("Invalid email address."));

        mockMvc.perform(put("/api/v1/notifications/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"recipientEmail":"alerts@example.com","enabled":true}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.configured").value(true))
                .andExpect(jsonPath("$.recipientEmail").value("alerts@example.com"))
                .andExpect(jsonPath("$.maskedEmail").value("a***s@example.com"))
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.updatedAt").isNotEmpty());

        mockMvc.perform(get("/api/v1/notifications/settings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientEmail").value("alerts@example.com"))
                .andExpect(jsonPath("$.enabled").value(true));

        mockMvc.perform(put("/api/v1/notifications/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"recipientEmail":"updated@example.com","enabled":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recipientEmail").value("updated@example.com"))
                .andExpect(jsonPath("$.enabled").value(false));

        mockMvc.perform(options("/api/v1/notifications/settings")
                        .header("Origin", "https://roshini-ev.github.io")
                        .header("Access-Control-Request-Method", "PUT"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://roshini-ev.github.io"));
    }

    @Test
    void testEmailReportsSuccessAndFailureWithoutCreatingReadings() throws Exception {
        mockMvc.perform(post("/api/v1/notifications/test"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false));

        saveSettings("test-user@example.com", true);

        mockMvc.perform(post("/api/v1/notifications/test"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.recipientEmail").value("test-user@example.com"));

        verify(mailSender, times(1)).send(any(SimpleMailMessage.class));
        assertEquals(0, readingRepository.count());
        assertEquals(0, alertStateRepository.count());

        doThrow(new MailSendException("SMTP rejected")).when(mailSender).send(any(SimpleMailMessage.class));

        mockMvc.perform(post("/api/v1/notifications/test"))
                .andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.success").value(false));
    }

    @Test
    void transitionBasedAlertsDeduplicateAndRespectDisabledAndRestart() throws Exception {
        // 1. Disabled notifications -> no email sent on moderate blockage
        saveSettings("first@example.com", false);
        sendReadings(5, 15.0, 6); // reduced flow (~0.8 LPM) + rising water (15 cm) -> POSSIBLE_BLOCKAGE
        verify(mailSender, timeout(1000).times(0)).send(any(SimpleMailMessage.class));

        // Reset to NORMAL and enable notifications with updated recipient
        sendReadings(5, 26.0, 15); // normal flow (2.0 LPM) + normal dist (26 cm) -> NORMAL
        saveSettings("operator@example.com", true);

        // 2. NORMAL -> MODERATE sends 1 moderate alert to operator@example.com
        sendReadings(5, 15.0, 6);
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, timeout(2000).times(1)).send(captor.capture());

        SimpleMailMessage moderateMsg = captor.getValue();
        assertArrayEquals(new String[]{"operator@example.com"}, moderateMsg.getTo());
        assertEquals("FLOWMIND ALERT: Moderate Blockage Detected", moderateMsg.getSubject());
        assertNotNull(moderateMsg.getText());
        assertTrue(moderateMsg.getText().contains("gw-notif"));
        assertTrue(moderateMsg.getText().contains("L/min"));
        assertTrue(moderateMsg.getText().contains("cm"));

        // 3. Repeated MODERATE readings do not duplicate
        sendReadings(4, 15.0, 6);
        verify(mailSender, timeout(1000).times(1)).send(any(SimpleMailMessage.class));

        // 4. Simulate backend restart (in-memory detector cleared, DB alert state preserved) -> still no duplicate
        classificationService.resetGateway("gw-notif");
        sendReadings(5, 15.0, 6);
        verify(mailSender, timeout(1000).times(1)).send(any(SimpleMailMessage.class));

        // 5. MODERATE -> SEVERE sends critical alert
        sendReadings(5, 8.0, 1); // very low flow (~0.13 LPM) + high level (8 cm) -> SEVERE_BLOCKAGE
        verify(mailSender, timeout(2000).times(2)).send(captor.capture());
        SimpleMailMessage severeMsg = captor.getValue();
        assertEquals("FLOWMIND CRITICAL ALERT: Severe Blockage Detected", severeMsg.getSubject());
        assertNotNull(severeMsg.getText());
        assertTrue(severeMsg.getText().contains("SEVERE BLOCKAGE"));

        // 6. Repeated SEVERE readings do not duplicate
        sendReadings(3, 8.0, 1);
        verify(mailSender, timeout(1000).times(2)).send(any(SimpleMailMessage.class));

        // 7. SEVERE -> MODERATE (confirmed by 3 consecutive readings) sends moderate alert
        sendReadings(5, 15.0, 6);
        verify(mailSender, timeout(2000).times(3)).send(any(SimpleMailMessage.class));

        // 8. Recovery to NORMAL does not send email, and subsequent new blockage sends a new alert
        sendReadings(5, 26.0, 15);
        verify(mailSender, timeout(1000).times(3)).send(any(SimpleMailMessage.class));

        sendReadings(5, 8.0, 1);
        verify(mailSender, timeout(2000).times(4)).send(any(SimpleMailMessage.class));
    }

    private void saveSettings(String email, boolean enabled) throws Exception {
        String payload = String.format("{\"recipientEmail\":\"%s\",\"enabled\":%s}", email, enabled);
        mockMvc.perform(put("/api/v1/notifications/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk());
    }

    private void sendReadings(int count, double distanceCm, int pulsesPerSecond) throws Exception {
        String payload = String.format(
                "{\"gatewayId\":\"gw-notif\",\"distanceCm\":%.1f,\"pulsesPerSecond\":%d,\"totalPulses\":100}",
                distanceCm, pulsesPerSecond
        );
        for (int i = 0; i < count; i++) {
            mockMvc.perform(post("/api/v1/readings")
                            .header("X-API-Key", "test-secret-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload))
                    .andExpect(status().isCreated());
        }
    }
}
