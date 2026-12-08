package org.bank.audit.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties({IntegrityProperties.class, AccessProperties.class})
public class AuditConfiguration {

    /** Single time source (UTC) so time-dependent logic is deterministic in tests. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
