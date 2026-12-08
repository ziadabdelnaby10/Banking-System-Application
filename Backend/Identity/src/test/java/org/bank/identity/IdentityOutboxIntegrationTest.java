package org.bank.identity;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Login attempts produce outbox events (gap I2) that never contain the password. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"dev", "test"})
class IdentityOutboxIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;

    @Test
    void aFailedLoginIsRecordedAsAnEventWithoutTheSubmittedPassword() throws Exception {
        String password = "Wr0ng!Secret#Value";
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"nobody-outbox\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isUnauthorized());

        List<Map<String, Object>> rows = jdbc.queryForList(
                "select aggregate_type, event_type, payload::text as payload from outbox_events "
                        + "where payload->>'username' = 'nobody-outbox'");
        assertEquals(1, rows.size());
        assertEquals("USER", rows.get(0).get("aggregate_type"));
        assertEquals("identity.login-failed", rows.get(0).get("event_type"));
        assertFalse(rows.get(0).get("payload").toString().contains(password));
    }
}
