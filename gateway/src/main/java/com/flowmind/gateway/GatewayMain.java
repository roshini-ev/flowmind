package com.flowmind.gateway;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

public class GatewayMain {

    public static void main(String[] args) {
        Path envPath = Path.of(".env");
        if (!Files.isRegularFile(envPath)) {
            envPath = Path.of("..", ".env");
        }

        GatewayConfig config = GatewayConfig.load(envPath);
        if (args.length > 0 && args[0] != null && !args[0].isBlank()) {
            config = new GatewayConfig(
                    config.backendUrl(),
                    config.apiKey(),
                    config.gatewayId(),
                    args[0].trim(),
                    config.baudRate(),
                    config.calibrationFactor(),
                    config.maxRetryQueueSize(),
                    config.reconnectDelayMs()
            );
        }

        Path pidFile = Path.of("gateway", ".gateway.pid");
        if (!Files.isDirectory(pidFile.getParent())) {
            pidFile = Path.of(".gateway.pid");
        }
        writePidFile(pidFile);

        CloudUploader uploader = new CloudUploader(config);
        GatewayRunner runner = new GatewayRunner(config, uploader);

        Path finalPidFile = pidFile;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            runner.stop();
            deletePidFile(finalPidFile);
        }, "flowmind-gateway-shutdown"));

        runner.run();
    }

    private static void writePidFile(Path pidFile) {
        try {
            Files.writeString(pidFile, String.valueOf(ProcessHandle.current().pid()));
        } catch (IOException ignored) {
        }
    }

    private static void deletePidFile(Path pidFile) {
        try {
            Files.deleteIfExists(pidFile);
        } catch (IOException ignored) {
        }
    }
}
