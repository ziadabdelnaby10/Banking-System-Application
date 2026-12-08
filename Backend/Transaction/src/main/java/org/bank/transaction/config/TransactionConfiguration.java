package org.bank.transaction.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties({TransactionProperties.class, RecoveryProperties.class})
public class TransactionConfiguration {

    /** Single time source (UTC) so time-dependent logic (daily limits, expiry) is deterministic in tests. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
