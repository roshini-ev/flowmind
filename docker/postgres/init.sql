-- FLOWMIND PostgreSQL Schema Initialization
CREATE TABLE IF NOT EXISTS sensor_readings (
    id BIGSERIAL PRIMARY KEY,
    recorded_at TIMESTAMPTZ NOT NULL,
    gateway_id VARCHAR(64) NOT NULL,
    distance_cm DOUBLE PRECISION,
    pulses_per_second INTEGER NOT NULL,
    total_pulses BIGINT NOT NULL,
    flow_rate_lpm DOUBLE PRECISION,
    blockage_status VARCHAR(32) NOT NULL,
    sensor_health VARCHAR(48) NOT NULL,
    explanation VARCHAR(500),
    simulated BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_sensor_readings_recorded_at
    ON sensor_readings (recorded_at DESC);

CREATE INDEX IF NOT EXISTS idx_sensor_readings_gateway_recorded
    ON sensor_readings (gateway_id, recorded_at DESC);

CREATE TABLE IF NOT EXISTS gateway_status (
    gateway_id VARCHAR(64) PRIMARY KEY,
    last_seen_at TIMESTAMPTZ NOT NULL,
    last_upload_at TIMESTAMPTZ,
    esp32_connected BOOLEAN NOT NULL DEFAULT FALSE,
    com_port VARCHAR(32),
    last_message VARCHAR(255),
    readings_count BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS notification_settings (
    id BIGINT PRIMARY KEY,
    recipient_email VARCHAR(254),
    enabled BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE IF NOT EXISTS notification_alert_state (
    gateway_id VARCHAR(64) PRIMARY KEY,
    last_confirmed_status VARCHAR(32),
    last_alerted_status VARCHAR(32),
    last_alerted_at TIMESTAMPTZ,
    updated_at TIMESTAMPTZ NOT NULL
);
