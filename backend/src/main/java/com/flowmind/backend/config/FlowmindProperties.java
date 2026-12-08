package com.flowmind.backend.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Arrays;
import java.util.List;

@ConfigurationProperties(prefix = "flowmind")
public class FlowmindProperties {

    private final Gateway gateway = new Gateway();
    private final Cors cors = new Cors();
    private final Detection detection = new Detection();
    private final Notifications notifications = new Notifications();

    public Gateway getGateway() {
        return gateway;
    }

    public Cors getCors() {
        return cors;
    }

    public Detection getDetection() {
        return detection;
    }

    public Notifications getNotifications() {
        return notifications;
    }

    public static class Gateway {
        private String apiKey = "";
        private int staleTimeoutSec = 10;
        private int offlineTimeoutSec = 20;

        public String getApiKey() {
            return apiKey;
        }

        public void setApiKey(String apiKey) {
            this.apiKey = apiKey;
        }

        public int getStaleTimeoutSec() {
            return staleTimeoutSec;
        }

        public void setStaleTimeoutSec(int staleTimeoutSec) {
            this.staleTimeoutSec = staleTimeoutSec;
        }

        public int getOfflineTimeoutSec() {
            return offlineTimeoutSec;
        }

        public void setOfflineTimeoutSec(int offlineTimeoutSec) {
            this.offlineTimeoutSec = offlineTimeoutSec;
        }
    }

    public static class Cors {
        private String allowedOrigins = "http://localhost:5500,http://127.0.0.1:5500";

        public String getAllowedOrigins() {
            return allowedOrigins;
        }

        public void setAllowedOrigins(String allowedOrigins) {
            this.allowedOrigins = allowedOrigins;
        }

        public List<String> originList() {
            return Arrays.stream(allowedOrigins.split(","))
                    .map(String::trim)
                    .filter(s -> !s.isEmpty())
                    .toList();
        }
    }

    public static class Detection {
        private double calibrationFactor = 7.5;
        private double normalFlowMinLpm = 1.50;
        private double veryLowFlowMaxLpm = 0.40;
        private double normalDistanceMinExclusiveCm = 20.0;
        private double highDistanceMaxInclusiveCm = 12.0;
        private int averagingWindowSize = 3;
        private int requiredConsecutiveReadings = 3;

        public double getCalibrationFactor() {
            return calibrationFactor;
        }

        public void setCalibrationFactor(double calibrationFactor) {
            this.calibrationFactor = calibrationFactor;
        }

        public double getNormalFlowMinLpm() {
            return normalFlowMinLpm;
        }

        public void setNormalFlowMinLpm(double normalFlowMinLpm) {
            this.normalFlowMinLpm = normalFlowMinLpm;
        }

        public double getVeryLowFlowMaxLpm() {
            return veryLowFlowMaxLpm;
        }

        public void setVeryLowFlowMaxLpm(double veryLowFlowMaxLpm) {
            this.veryLowFlowMaxLpm = veryLowFlowMaxLpm;
        }

        public double getNormalDistanceMinExclusiveCm() {
            return normalDistanceMinExclusiveCm;
        }

        public void setNormalDistanceMinExclusiveCm(double normalDistanceMinExclusiveCm) {
            this.normalDistanceMinExclusiveCm = normalDistanceMinExclusiveCm;
        }

        public double getHighDistanceMaxInclusiveCm() {
            return highDistanceMaxInclusiveCm;
        }

        public void setHighDistanceMaxInclusiveCm(double highDistanceMaxInclusiveCm) {
            this.highDistanceMaxInclusiveCm = highDistanceMaxInclusiveCm;
        }

        public int getAveragingWindowSize() {
            return averagingWindowSize;
        }

        public void setAveragingWindowSize(int averagingWindowSize) {
            this.averagingWindowSize = averagingWindowSize;
        }

        public int getRequiredConsecutiveReadings() {
            return requiredConsecutiveReadings;
        }

        public void setRequiredConsecutiveReadings(int requiredConsecutiveReadings) {
            this.requiredConsecutiveReadings = requiredConsecutiveReadings;
        }
    }

    public static class Notifications {
        private String fromAddress = "";
        private long cooldownSeconds = 0;

        public String getFromAddress() {
            return fromAddress;
        }

        public void setFromAddress(String fromAddress) {
            this.fromAddress = fromAddress;
        }

        public long getCooldownSeconds() {
            return cooldownSeconds;
        }

        public void setCooldownSeconds(long cooldownSeconds) {
            this.cooldownSeconds = cooldownSeconds;
        }
    }
}
