package org.bank.account.messaging;

import com.jayway.jsonpath.JsonPath;
import org.bank.account.support.TestIdentity;
import org.bank.account.support.TestUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Ledger balance events end to end: applied, stale versions ignored, other Ledger events skipped. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = {
        "bank.account.consumer.enabled=true",
        "bank.account.consumer.replicas=1",
        "bank.account.consumer.partitions=1",
        "spring.kafka.consumer.auto-offset-reset=earliest"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LedgerBalanceEventConsumerIntegrationTest {

    private static final String TOPIC = "bank.ledger.v1";

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");
    @Container
    static KafkaContainer kafka = new KafkaContainer("apache/kafka:3.8.0");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
        registry.add("spring.kafka.bootstrap-servers", kafka::getBootstrapServers);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired KafkaTemplate<String, String> template;

    @Test
    void balanceEventsUpdateTheAccountAndStaleOnesAreIgnored() throws Exception {
        UUID accountId = openAccount();

        publish("ledger.batch-posted", accountId, "{\"batchRef\":\"B-1\"}");
        publish("ledger.balance-updated", accountId, snapshot(accountId, "150.75", "100.25", 2));
        publish("ledger.balance-updated", accountId, snapshot(accountId, "1.00", "1.00", 1));

        await().atMost(Duration.ofSeconds(60)).untilAsserted(() -> assertThat(ledgerBalance(accountId))
                .isEqualByComparingTo("150.75"));
        Thread.sleep(2_000);
        assertThat(ledgerBalance(accountId)).isEqualByComparingTo("150.75");
        assertThat(jdbc.queryForObject("select balance_version from accounts where id = ?", Long.class, accountId))
                .isEqualTo(2L);
    }

    private BigDecimal ledgerBalance(UUID accountId) {
        return jdbc.queryForObject("select ledger_balance from accounts where id = ?", BigDecimal.class, accountId);
    }

    private void publish(String eventType, UUID accountId, String payload) throws Exception {
        String message = """
                {"eventId":"%s","eventType":"%s","aggregateType":"AccountBalance","aggregateId":"%s",
                 "occurredAt":"2026-01-01T10:00:00Z","correlationId":"corr-it","schemaVersion":1,"payload":%s}
                """.formatted(UUID.randomUUID(), eventType, accountId, payload);
        template.send(TOPIC, accountId.toString(), message).get();
    }

    private static String snapshot(UUID accountId, String ledger, String available, long version) {
        return "{\"accountId\":\"%s\",\"ledgerBalance\":%s,\"availableBalance\":%s,\"balanceVersion\":%d}"
                .formatted(accountId, ledger, available, version);
    }

    private UUID openAccount() throws Exception {
        TestUser admin = TestUser.admin();
        String body = "{\"customerId\":\"" + UUID.randomUUID()
                + "\",\"productCode\":\"SAVINGS_STD\",\"currency\":\"EGP\",\"branchCode\":\"BR001\"}";
        String response = mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + TestIdentity.get().tokenFor(admin))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(response, "$.id"));
    }
}
