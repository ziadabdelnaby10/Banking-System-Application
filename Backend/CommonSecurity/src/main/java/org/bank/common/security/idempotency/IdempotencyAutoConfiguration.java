package org.bank.common.security.idempotency;

import jakarta.servlet.Filter;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Registers the {@link IdempotencyFilter} for servlet services that set {@code bank.idempotency.enabled=true}
 * and have a {@link JdbcTemplate}.
 */
@AutoConfiguration(afterName = {
        "org.springframework.boot.jdbc.autoconfigure.JdbcTemplateAutoConfiguration",
        "org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration"})
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnClass({JdbcTemplate.class, Filter.class})
@ConditionalOnProperty(prefix = "bank.idempotency", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(IdempotencyProperties.class)
public class IdempotencyAutoConfiguration {

    @Bean
    @ConditionalOnBean(JdbcTemplate.class)
    @ConditionalOnMissingBean
    IdempotencyStore idempotencyStore(JdbcTemplate jdbcTemplate) {
        return new IdempotencyStore(jdbcTemplate);
    }

    @Bean
    @ConditionalOnBean(IdempotencyStore.class)
    @ConditionalOnMissingBean
    IdempotencyPurger idempotencyPurger(IdempotencyStore store, IdempotencyProperties properties) {
        return new IdempotencyPurger(store, properties.purgeInterval());
    }

    @Bean
    @ConditionalOnBean(IdempotencyStore.class)
    @ConditionalOnMissingBean(name = "idempotencyFilterRegistration")
    FilterRegistrationBean<Filter> idempotencyFilterRegistration(IdempotencyStore store,
                                                                 IdempotencyProperties properties,
                                                                 JsonMapper jsonMapper) {
        FilterRegistrationBean<Filter> registration =
                new FilterRegistrationBean<>(new IdempotencyFilter(store, properties, jsonMapper));
        // After the Spring Security chain (order -100) so the caller is authenticated, before MVC.
        registration.setOrder(0);
        return registration;
    }
}
