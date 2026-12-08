package org.bank.account;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The shared Idempotency-Key filter on the real open-account endpoint and a real PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "bank.idempotency.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountIdempotencyIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired org.bank.common.security.idempotency.IdempotencyStore store;

    private final TestIdentity identity = TestIdentity.get();

    @Test
    void retryWithTheSameKeyReturnsTheFirstAccountAndCreatesNoSecondOne() throws Exception {
        UUID customerId = UUID.randomUUID();
        String key = "open-" + UUID.randomUUID();
        TestUser teller = TestUser.teller("BR001");

        String first = openWithKey(teller, customerId, key).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        ResultActions retry = openWithKey(teller, customerId, key);
        String second = retry.andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andReturn().getResponse().getContentAsString();

        assertThat(JsonPath.<String>read(second, "$.id")).isEqualTo(JsonPath.<String>read(first, "$.id"));
        assertThat(jdbc.queryForObject("select count(*) from accounts where customer_id = ?", Integer.class, customerId))
                .isEqualTo(1);
    }

    @Test
    void expiredRecordsArePurged() {
        jdbc.update("insert into idempotency_records (owner, key_value, request_hash, status, expires_at)"
                + " values ('u', 'expired-key-1', repeat('a', 64), 'COMPLETED', now() - interval '1 hour')");

        assertThat(store.purgeExpired()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from idempotency_records where key_value = 'expired-key-1'",
                Integer.class)).isZero();
    }

    @Test
    void sameKeyForADifferentRequestIsRejected() throws Exception {
        String key = "open-" + UUID.randomUUID();
        TestUser teller = TestUser.teller("BR001");

        openWithKey(teller, UUID.randomUUID(), key).andExpect(status().isCreated());
        openWithKey(teller, UUID.randomUUID(), key).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void requestsWithoutAKeyAreNotDeduplicated() throws Exception {
        UUID customerId = UUID.randomUUID();
        TestUser teller = TestUser.teller("BR001");

        mvc.perform(request(teller, customerId, null)).andExpect(status().isCreated());
        mvc.perform(request(teller, customerId, null)).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("select count(*) from accounts where customer_id = ?", Integer.class, customerId))
                .isEqualTo(2);
    }

    private ResultActions openWithKey(TestUser caller, UUID customerId, String key) throws Exception {
        return mvc.perform(request(caller, customerId, key));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request(
            TestUser caller, UUID customerId, String key) {
        var builder = MockMvcRequestBuilders.post("/api/v1/accounts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"customerId\":\"" + customerId + "\",\"productCode\":\"SAVINGS_STD\",\"currency\":\"EGP\","
                        + "\"branchCode\":\"BR001\"}");
        return key == null ? builder : builder.header("Idempotency-Key", key);
    }
}
