package com.flowmind.backend.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "gateway_status")
public class GatewayStatusEntity {

    @Id
    @Column(name = "gateway_id", length = 64)
    private String gatewayId;

    @Column(name = "last_seen_at", nullable = false)
    private Instant lastSeenAt;

    @Column(name = "last_upload_at")
    private Instant lastUploadAt;

    @Column(name = "esp32_connected", nullable = false)
    private boolean esp32Connected;

    @Column(name = "com_port", length = 32)
    private String comPort;

    @Column(name = "last_message", length = 255)
    private String lastMessage;

    @Column(name = "readings_count", nullable = false)
    private long readingsCount;

    public String getGatewayId() {
        return gatewayId;
    }

    public void setGatewayId(String gatewayId) {
        this.gatewayId = gatewayId;
    }

    public Instant getLastSeenAt() {
        return lastSeenAt;
    }

    public void setLastSeenAt(Instant lastSeenAt) {
        this.lastSeenAt = lastSeenAt;
    }

    public Instant getLastUploadAt() {
        return lastUploadAt;
    }

    public void setLastUploadAt(Instant lastUploadAt) {
        this.lastUploadAt = lastUploadAt;
    }

    public boolean isEsp32Connected() {
        return esp32Connected;
    }

    public void setEsp32Connected(boolean esp32Connected) {
        this.esp32Connected = esp32Connected;
    }

    public String getComPort() {
        return comPort;
    }

    public void setComPort(String comPort) {
        this.comPort = comPort;
    }

    public String getLastMessage() {
        return lastMessage;
    }

    public void setLastMessage(String lastMessage) {
        this.lastMessage = lastMessage;
    }

    public long getReadingsCount() {
        return readingsCount;
    }

    public void setReadingsCount(long readingsCount) {
        this.readingsCount = readingsCount;
    }
}
