package com.flowmind.service;

import com.fazecast.jSerialComm.SerialPort;
import com.flowmind.model.SensorData;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Manages USB serial communication with the ESP32 using jSerialComm at 115200 baud.
 * Reads lines continuously on a background daemon thread without blocking the JavaFX UI thread.
 */
public class SerialCommunication {

    public static final int BAUD_RATE = 115200;
    private static final int READ_TIMEOUT_MS = 1000;

    /**
     * Represents an available serial COM port.
     */
    public record PortInfo(String systemPortName, String descriptiveName) {
        @Override
        public String toString() {
            if (descriptiveName == null || descriptiveName.isBlank()
                    || descriptiveName.equalsIgnoreCase(systemPortName)) {
                return systemPortName;
            }
            return systemPortName + " — " + descriptiveName;
        }
    }

    /**
     * Callback interface for serial events. Implementations should marshal UI updates
     * onto the JavaFX Application Thread via {@code Platform.runLater}.
     */
    public interface SerialListener {
        void onConnected(String portName);

        void onDisconnected(String reason, boolean unexpected);

        void onDataReceived(SensorData data);

        void onInvalidData(String rawLine, String errorMessage);

        void onError(String message);
    }

    private final SerialListener listener;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private volatile SerialPort activePort;
    private volatile Thread readerThread;

    public SerialCommunication(SerialListener listener) {
        this.listener = listener;
    }

    /**
     * Detects currently available system COM ports.
     */
    public List<PortInfo> detectAvailablePorts() {
        SerialPort[] ports = SerialPort.getCommPorts();
        return Arrays.stream(ports)
                .map(p -> new PortInfo(p.getSystemPortName(), p.getDescriptivePortName()))
                .toList();
    }

    /**
     * Opens the specified COM port at 115200 baud (8N1) and starts continuous reading.
     */
    public synchronized boolean connect(String portName) {
        if (portName == null || portName.isBlank()) {
            listener.onError("No COM port selected.");
            return false;
        }

        if (isConnected()) {
            disconnectInternal("Reconnecting to " + portName, false);
        }

        SerialPort port;
        try {
            port = SerialPort.getCommPort(portName);
        } catch (Exception ex) {
            listener.onError("Unable to locate port " + portName + ": " + ex.getMessage());
            return false;
        }

        port.setBaudRate(BAUD_RATE);
        port.setNumDataBits(8);
        port.setNumStopBits(SerialPort.ONE_STOP_BIT);
        port.setParity(SerialPort.NO_PARITY);
        port.setComPortTimeouts(SerialPort.TIMEOUT_READ_SEMI_BLOCKING, READ_TIMEOUT_MS, 0);

        if (!port.openPort()) {
            listener.onError("Failed to open " + portName + " (port may be busy or disconnected).");
            return false;
        }

        this.activePort = port;
        this.running.set(true);

        Thread thread = new Thread(() -> readLoop(port, portName), "flowmind-serial-reader");
        thread.setDaemon(true);
        this.readerThread = thread;
        thread.start();

        listener.onConnected(portName);
        return true;
    }

    /**
     * Disconnects the active serial port cleanly.
     */
    public synchronized void disconnect() {
        disconnectInternal("Disconnected by user", false);
    }

    public boolean isConnected() {
        SerialPort port = activePort;
        return running.get() && port != null && port.isOpen();
    }

    private void disconnectInternal(String reason, boolean unexpected) {
        boolean wasRunning = running.getAndSet(false);
        SerialPort port = activePort;
        activePort = null;

        if (port != null && port.isOpen()) {
            try {
                port.closePort();
            } catch (Exception ignored) {
                // Port may already be physically unplugged
            }
        }

        Thread thread = readerThread;
        readerThread = null;
        if (thread != null && thread != Thread.currentThread()) {
            thread.interrupt();
        }

        if (wasRunning) {
            listener.onDisconnected(reason, unexpected);
        }
    }

    private void readLoop(SerialPort port, String portName) {
        byte[] buffer = new byte[1024];
        StringBuilder lineBuffer = new StringBuilder();

        try {
            while (running.get() && port.isOpen()) {
                int bytesRead = port.readBytes(buffer, buffer.length);
                if (bytesRead < 0) {
                    if (running.get()) {
                        disconnectInternal("Connection lost on " + portName, true);
                    }
                    return;
                }
                if (bytesRead == 0) {
                    continue;
                }

                String chunk = new String(buffer, 0, bytesRead, StandardCharsets.UTF_8);
                for (int i = 0; i < chunk.length(); i++) {
                    char ch = chunk.charAt(i);
                    if (ch == '\n') {
                        String line = lineBuffer.toString().trim();
                        lineBuffer.setLength(0);
                        if (!line.isEmpty()) {
                            processLine(line);
                        }
                    } else if (ch != '\r') {
                        if (lineBuffer.length() < 512) {
                            lineBuffer.append(ch);
                        } else {
                            // Guard against runaway garbage without newlines
                            String corrupted = lineBuffer.toString();
                            lineBuffer.setLength(0);
                            listener.onInvalidData(corrupted, "Serial line exceeded maximum length");
                        }
                    }
                }
            }
        } catch (Exception ex) {
            if (running.get()) {
                listener.onError("Serial read error on " + portName + ": " + ex.getMessage());
                disconnectInternal("Serial error on " + portName, true);
            }
        }
    }

    private void processLine(String line) {
        try {
            SensorData data = SensorData.parse(line);
            listener.onDataReceived(data);
        } catch (IllegalArgumentException ex) {
            listener.onInvalidData(line, ex.getMessage());
        }
    }
}
