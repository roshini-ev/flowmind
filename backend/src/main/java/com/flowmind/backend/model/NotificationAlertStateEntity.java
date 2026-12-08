package com.flowmind.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "notification_alert_state")
public class NotificationAlertStateEntity {

    @Id
    @Column(name = "gateway_id", length = 64)
    private String gatewayId;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_confirmed_status", length = 32)
    private BlockageStatus lastConfirmedStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_alerted_status", length = 32)
    private BlockageStatus lastAlertedStatus;

    @Column(name = "last_alerted_at")
    private Instant lastAlertedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public String getGatewayId() {
        return gatewayId;
    }

    public void setGatewayId(String gatewayId) {
        this.gatewayId = gatewayId;
    }

    public BlockageStatus getLastConfirmedStatus() {
        return lastConfirmedStatus;
    }

    public void setLastConfirmedStatus(BlockageStatus lastConfirmedStatus) {
        this.lastConfirmedStatus = lastConfirmedStatus;
    }

    public BlockageStatus getLastAlertedStatus() {
        return lastAlertedStatus;
    }

    public void setLastAlertedStatus(BlockageStatus lastAlertedStatus) {
        this.lastAlertedStatus = lastAlertedStatus;
    }

    public Instant getLastAlertedAt() {
        return lastAlertedAt;
    }

    public void setLastAlertedAt(Instant lastAlertedAt) {
        this.lastAlertedAt = lastAlertedAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(Instant updatedAt) {
        this.updatedAt = updatedAt;
    }
}
