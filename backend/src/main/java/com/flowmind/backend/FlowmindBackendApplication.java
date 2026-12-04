package com.flowmind.backend;

import com.flowmind.backend.config.FlowmindProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(FlowmindProperties.class)
public class FlowmindBackendApplication {

    public static void main(String[] args) {
        SpringApplication.run(FlowmindBackendApplication.class, args);
    }
}
