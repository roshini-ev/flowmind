package com.flowmind.backend.model;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(
        name = "sensor_readings",
        indexes = {
                @Index(name = "idx_sensor_readings_recorded_at", columnList = "recorded_at DESC"),
                @Index(name = "idx_sensor_readings_gateway_recorded", columnList = "gateway_id, recorded_at DESC")
        }
)
public class SensorReadingEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recorded_at", nullable = false)
    private Instant recordedAt;

    @Column(name = "gateway_id", nullable = false, length = 64)
    private String gatewayId;

    @Column(name = "distance_cm")
    private Double distanceCm;

    @Column(name = "pulses_per_second", nullable = false)
    private Integer pulsesPerSecond;

    @Column(name = "total_pulses", nullable = false)
    private Long totalPulses;

    @Column(name = "flow_rate_lpm")
    private Double flowRateLpm;

    @Enumerated(EnumType.STRING)
    @Column(name = "blockage_status", nullable = false, length = 32)
    private BlockageStatus blockageStatus;

    @Column(name = "sensor_health", nullable = false, length = 48)
    private String sensorHealth;

    @Column(name = "explanation", length = 500)
    private String explanation;

    @Column(name = "simulated", nullable = false)
    private boolean simulated;

    public Long getId() {
        return id;
    }

    public Instant getRecordedAt() {
        return recordedAt;
    }

    public void setRecordedAt(Instant recordedAt) {
        this.recordedAt = recordedAt;
    }

    public String getGatewayId() {
        return gatewayId;
    }

    public void setGatewayId(String gatewayId) {
        this.gatewayId = gatewayId;
    }

    public Double getDistanceCm() {
        return distanceCm;
    }

    public void setDistanceCm(Double distanceCm) {
        this.distanceCm = distanceCm;
    }

    public Integer getPulsesPerSecond() {
        return pulsesPerSecond;
    }

    public void setPulsesPerSecond(Integer pulsesPerSecond) {
        this.pulsesPerSecond = pulsesPerSecond;
    }

    public Long getTotalPulses() {
        return totalPulses;
    }

    public void setTotalPulses(Long totalPulses) {
        this.totalPulses = totalPulses;
    }

    public Double getFlowRateLpm() {
        return flowRateLpm;
    }

    public void setFlowRateLpm(Double flowRateLpm) {
        this.flowRateLpm = flowRateLpm;
    }

    public BlockageStatus getBlockageStatus() {
        return blockageStatus;
    }

    public void setBlockageStatus(BlockageStatus blockageStatus) {
        this.blockageStatus = blockageStatus;
    }

    public String getSensorHealth() {
        return sensorHealth;
    }

    public void setSensorHealth(String sensorHealth) {
        this.sensorHealth = sensorHealth;
    }

    public String getExplanation() {
        return explanation;
    }

    public void setExplanation(String explanation) {
        this.explanation = explanation;
    }

    public boolean isSimulated() {
        return simulated;
    }

    public void setSimulated(boolean simulated) {
        this.simulated = simulated;
    }
}
