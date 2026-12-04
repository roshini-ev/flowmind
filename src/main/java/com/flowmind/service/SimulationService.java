package com.flowmind.service;

import com.flowmind.model.SensorData;

import java.time.Instant;
import java.util.Random;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Generates simulated ESP32 ultrasonic and water-flow readings so the dashboard
 * can be tested without physical hardware attached.
 */
public class SimulationService {

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "flowmind-simulation");
        t.setDaemon(true);
        return t;
    });
    private final Random random = new Random();

    private ScheduledFuture<?> task;
    private volatile boolean running = false;

    private volatile double targetDistanceCm = 26.5;
    private volatile int targetPulsesPerSecond = 14;
    private volatile long totalPulses = 0;
    private volatile boolean simulateSensorError = false;
    private volatile boolean simulateFlowUnavailable = false;
    private volatile boolean jitterEnabled = true;

    public synchronized void start(Consumer<SensorData> onReading) {
        if (running) {
            return;
        }
        running = true;
        task = scheduler.scheduleAtFixedRate(() -> {
            if (!running) {
                return;
            }
            SensorData reading = nextReading();
            onReading.accept(reading);
        }, 0, 1000, TimeUnit.MILLISECONDS);
    }

    public synchronized void stop() {
        running = false;
        if (task != null) {
            task.cancel(false);
            task = null;
        }
    }

    public synchronized void shutdown() {
        stop();
        scheduler.shutdownNow();
    }

    public boolean isRunning() {
        return running;
    }

    public void setTargetDistanceCm(double distanceCm) {
        this.simulateSensorError = false;
        this.targetDistanceCm = Math.max(0.0, Math.min(400.0, distanceCm));
    }

    public double getTargetDistanceCm() {
        return targetDistanceCm;
    }

    public void setTargetPulsesPerSecond(int pulsesPerSecond) {
        this.targetPulsesPerSecond = Math.max(0, pulsesPerSecond);
    }

    public int getTargetPulsesPerSecond() {
        return targetPulsesPerSecond;
    }

    public void setSimulateSensorError(boolean simulateSensorError) {
        this.simulateSensorError = simulateSensorError;
    }

    public boolean isSimulateSensorError() {
        return simulateSensorError;
    }

    public void setSimulateFlowUnavailable(boolean simulateFlowUnavailable) {
        this.simulateFlowUnavailable = simulateFlowUnavailable;
    }

    public boolean isSimulateFlowUnavailable() {
        return simulateFlowUnavailable;
    }

    public void setJitterEnabled(boolean jitterEnabled) {
        this.jitterEnabled = jitterEnabled;
    }

    public void setNormalPreset() {
        setTargetDistanceCm(26.5);
        setTargetPulsesPerSecond(14);
    }

    public void setReducedFlowPreset() {
        setTargetDistanceCm(24.0);
        setTargetPulsesPerSecond(3);
    }

    public void setNoFlowPreset() {
        setTargetDistanceCm(26.5);
        setTargetPulsesPerSecond(0);
    }

    public void setMinorBlockagePreset() {
        setTargetDistanceCm(17.5);
        setTargetPulsesPerSecond(9);
    }

    public void setModerateBlockagePreset() {
        setTargetDistanceCm(11.5);
        setTargetPulsesPerSecond(5);
    }

    public void setSevereBlockagePreset() {
        setTargetDistanceCm(5.0);
        setTargetPulsesPerSecond(1);
    }

    public synchronized void resetCounters() {
        totalPulses = 0;
    }

    /**
     * Produces a single simulated {@link SensorData} sample.
     */
    public synchronized SensorData nextReading() {
        double distance;
        if (simulateSensorError) {
            distance = Double.NaN;
        } else if (jitterEnabled) {
            double jitter = (random.nextDouble() - 0.5) * 0.4; // +/- 0.2 cm
            distance = Math.round(Math.max(0.0, targetDistanceCm + jitter) * 10.0) / 10.0;
        } else {
            distance = Math.round(targetDistanceCm * 10.0) / 10.0;
        }

        int pulses;
        if (simulateFlowUnavailable) {
            pulses = SensorData.FLOW_UNAVAILABLE;
        } else {
            pulses = targetPulsesPerSecond;
            if (jitterEnabled && pulses > 0) {
                int delta = random.nextInt(3) - 1; // -1, 0, +1
                pulses = Math.max(0, pulses + delta);
            }
            totalPulses += pulses;
        }

        return new SensorData(distance, pulses, totalPulses, Instant.now(), true);
    }
}
