package com.Incident_Service.Service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "ercp.erss.simulator.enabled", havingValue = "true")
public class ErssSimulatorConfiguration {
    @Bean
    ErssTransport localErssSimulator(@Value("${ercp.erss.simulator.available:true}") boolean available) {
        return submission -> {
            if (!available) throw new ErssTransport.Unavailable();
            // Replaying an acknowledgement always returns the same case reference.
            return "SIM-" + submission.requestId();
        };
    }
}
