package com.flowmind.gateway;

import com.fazecast.jSerialComm.SerialPort;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Connects to the ESP32-S3 over USB serial at 115200 baud, parses {@code distance,pulses,totalPulses}
 * lines, forwards readings to the cloud backend, and automatically reconnects if the ESP32 is unplugged.
 */
public class GatewayRunner {

    private static final int READ_TIMEOUT_MS = 1000;
    private static final DateTimeFormatter TS_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.systemDefault());

    private final GatewayConfig config;
    private final CloudUploader uploader;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile SerialPort activePort;

    public GatewayRunner(GatewayConfig config, CloudUploader uploader) {
        this.config = config;
        this.uploader = uploader;
    }

    public void run() {
        running.set(true);
        log("FLOWMIND Gateway started");
        log("Backend URL : " + config.backendUrl());
        log("Gateway ID  : " + config.gatewayId());
        log("Target Port : " + config.comPort() + " @ " + config.baudRate() + " baud");

        if (config.apiKey() == null || config.apiKey().isBlank()) {
            log("WARNING: FLOWMIND_DEVICE_API_KEY is empty! Cloud uploads will fail with 401/503 until configured.");
        }

        long lastHeartbeatMs = 0;
        while (running.get()) {
            String portName = resolvePortName();
            if (portName == null) {
                long now = System.currentTimeMillis();
                if (now - lastHeartbeatMs >= 10_000) {
                    uploader.flushQueue();
                    uploader.sendHeartbeat(false, null, "Waiting for ESP32 USB serial connection");
                    lastHeartbeatMs = now;
                }
                log("ESP32 not detected on any COM port. Retrying in " + (config.reconnectDelayMs() / 1000) + "s...");
                sleepQuietly(config.reconnectDelayMs());
                continue;
            }

            SerialPort port = SerialPort.getCommPort(portName);
            port.setBaudRate(config.baudRate());
            port.setNumDataBits(8);
            port.setNumStopBits(SerialPort.ONE_STOP_BIT);
            port.setParity(SerialPort.NO_PARITY);
            port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, READ_TIMEOUT_MS, 0);

            if (!port.openPort()) {
                log("Unable to open " + portName + " (busy or unavailable). Retrying in " + (config.reconnectDelayMs() / 1000) + "s...");
                uploader.sendHeartbeat(false, portName, "Port busy or unavailable");
                sleepQuietly(config.reconnectDelayMs());
                continue;
            }

            activePort = port;
            log("Connected to ESP32 on " + portName);
            uploader.sendHeartbeat(true, portName, "ESP32 serial connected");

            try {
                readLoop(port, portName);
            } finally {
                closePortQuietly(port);
                activePort = null;
                if (running.get()) {
                    log("ESP32 disconnected from " + portName + ". Waiting to reconnect...");
                    uploader.sendHeartbeat(false, portName, "ESP32 disconnected");
                    sleepQuietly(config.reconnectDelayMs());
                }
            }
        }

        log("FLOWMIND Gateway stopped.");
    }

    public void stop() {
        running.set(false);
        closePortQuietly(activePort);
    }

    private void readLoop(SerialPort port, String portName) {
        byte[] buffer = new byte[1024];
        StringBuilder lineBuffer = new StringBuilder();

        while (running.get() && port.isOpen()) {
            int bytesRead = port.readBytes(buffer, buffer.length);
            if (bytesRead < 0) {
                return; // Port disconnected
            }
            if (bytesRead == 0) {
                uploader.flushQueue();
                continue;
            }

            String chunk = new String(buffer, 0, bytesRead, StandardCharsets.UTF_8);
            for (int i = 0; i < chunk.length(); i++) {
                char ch = chunk.charAt(i);
                if (ch == '\n') {
                    String line = lineBuffer.toString().trim();
                    lineBuffer.setLength(0);
                    if (!line.isEmpty()) {
                        handleLine(line, portName);
                    }
                } else if (ch != '\r') {
                    if (lineBuffer.length() < 512) {
                        lineBuffer.append(ch);
                    } else {
                        lineBuffer.setLength(0);
                    }
                }
            }
        }
    }

    private void handleLine(String line, String portName) {
        SerialReading reading;
        try {
            reading = SerialReading.parse(line);
        } catch (IllegalArgumentException ex) {
            // Ignore ESP32 boot/startup messages and invalid lines cleanly
            log("Ignored serial line: \"" + line + "\" (" + ex.getMessage() + ")");
            return;
        }

        boolean uploaded = uploader.sendReading(reading, portName);
        double flowLpm = reading.flowRateLpm(config.calibrationFactor());
        String flowStr = Double.isNaN(flowLpm) ? "ERR" : String.format(Locale.US, "%.2f L/min", flowLpm);
        String distStr = reading.distanceCm() == null ? "ERR" : String.format(Locale.US, "%.1f cm", reading.distanceCm());

        if (uploaded) {
            String lastOk = uploader.getLastSuccessfulUploadAt() != null
                    ? TS_FMT.format(uploader.getLastSuccessfulUploadAt())
                    : "now";
            log(String.format(
                    Locale.US,
                    "Reading [%s] dist=%s, flow=%s, pulses=%d, total=%d | Cloud: OK (last upload: %s)",
                    portName, distStr, flowStr, reading.pulsesPerSecond(), reading.totalPulses(), lastOk
            ));
        } else {
            log(String.format(
                    Locale.US,
                    "Reading [%s] dist=%s, flow=%s | Cloud: RETRYING (queued=%d, err=%s)",
                    portName, distStr, flowStr, uploader.getPendingQueueSize(), uploader.getLastUploadError()
            ));
        }
    }

    String resolvePortName() {
        SerialPort[] ports = SerialPort.getCommPorts();
        if (ports == null || ports.length == 0) {
            return null;
        }
        String configured = config.comPort();
        if (configured != null && !configured.isBlank() && !"AUTO".equalsIgnoreCase(configured)) {
            for (SerialPort p : ports) {
                if (p.getSystemPortName().equalsIgnoreCase(configured.trim())) {
                    return p.getSystemPortName();
                }
            }
            return null;
        }

        List<SerialPort> portList = Arrays.asList(ports);
        // Prefer USB-to-UART descriptors commonly used by ESP32-S3 boards
        for (SerialPort p : portList) {
            String desc = (p.getDescriptivePortName() + " " + p.getPortDescription()).toUpperCase(Locale.ROOT);
            if (desc.contains("CP210") || desc.contains("CH340") || desc.contains("CH343")
                    || desc.contains("ESP32") || desc.contains("USB SERIAL") || desc.contains("JTAG")) {
                return p.getSystemPortName();
            }
        }
        if (portList.size() == 1) {
            return portList.get(0).getSystemPortName();
        }
        return portList.get(0).getSystemPortName();
    }

    private static void closePortQuietly(SerialPort port) {
        if (port != null && port.isOpen()) {
            try {
                port.closePort();
            } catch (Exception ignored) {
            }
        }
    }

    private static void sleepQuietly(int ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    private static void log(String message) {
        System.out.println("[" + TS_FMT.format(java.time.Instant.now()) + "] " + message);
    }
}
