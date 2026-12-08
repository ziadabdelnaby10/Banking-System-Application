package org.bank.transaction;

import com.jayway.jsonpath.JsonPath;
import org.bank.common.dto.dto.AccountInfo;
import org.bank.common.dto.enums.AccountStatus;
import org.bank.common.dto.enums.JournalBatchStatus;
import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.dto.response.JournalBatchResponse;
import org.bank.transaction.service.AccountGateway;
import org.bank.transaction.service.ApprovalGateway;
import org.bank.transaction.service.LedgerGateway;
import org.bank.transaction.service.StuckTransactionRecovery;
import org.bank.transaction.support.TestIdentity;
import org.bank.transaction.support.TestUser;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Recovery of transactions interrupted after approval, and cleanup of expired idempotency keys. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "bank.transaction.recovery.initial-delay=1h")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StuckTransactionRecoveryIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @MockitoBean AccountGateway accounts;
    @MockitoBean LedgerGateway ledger;
    @MockitoBean ApprovalGateway approvals;

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired StuckTransactionRecovery recovery;

    private final TestIdentity identity = TestIdentity.get();

    @BeforeEach
    void healthyCollaborators() {
        when(accounts.find(any())).thenAnswer(call -> new AccountInfo(call.getArgument(0), "BR001", "EGP", AccountStatus.ACTIVE));
        when(ledger.post(any())).thenAnswer(call -> {
            PostJournalBatchRequest request = call.getArgument(0);
            return new JournalBatchResponse(UUID.randomUUID(), request.batchRef(), request.sourceService(),
                    request.sourceEvent(), JournalBatchStatus.POSTED, UUID.randomUUID(), OffsetDateTime.now(), List.of());
        });
    }

    @Test
    void anInterruptedApprovedTransactionIsPostedOnceAndRecentOnesAreLeftAlone() throws Exception {
        String stuck = createTransfer("100.00");
        String recent = createTransfer("200.00");
        // Simulate a crash after approval: the rows are APPROVED but were never posted.
        jdbc.update("update transactions set status = 'APPROVED', ledger_batch_id = null, posted_at = null,"
                + " approved_by = created_by, updated_at = now() - interval '1 hour' where id = ?::uuid", stuck);
        jdbc.update("update transactions set status = 'APPROVED', ledger_batch_id = null, posted_at = null,"
                + " approved_by = created_by, updated_at = now() where id = ?::uuid", recent);
        org.mockito.Mockito.clearInvocations(ledger);

        assertThat(recovery.recoverStuck()).isEqualTo(1);
        assertThat(statusOf(stuck)).isEqualTo("POSTED");
        assertThat(statusOf(recent)).isEqualTo("APPROVED");
        verify(ledger, times(1)).post(any());

        assertThat(recovery.recoverStuck()).isZero();
    }

    @Test
    void expiredIdempotencyKeysAreDeleted() {
        UUID owner = UUID.randomUUID();
        jdbc.update("insert into idempotency_keys (id, created_by, key_value, request_hash, resource_type, resource_id,"
                + " correlation_id, expires_at) values (?, ?, 'old-key-0001', 'h', 'TRANSACTION', ?, 'c',"
                + " now() - interval '1 day')", UUID.randomUUID(), owner, UUID.randomUUID());
        jdbc.update("insert into idempotency_keys (id, created_by, key_value, request_hash, resource_type, resource_id,"
                + " correlation_id) values (?, ?, 'new-key-0001', 'h', 'TRANSACTION', ?, 'c')",
                UUID.randomUUID(), owner, UUID.randomUUID());

        assertThat(recovery.purgeExpiredKeys()).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from idempotency_keys where created_by = ?", Integer.class, owner))
                .isEqualTo(1);
    }

    private String createTransfer(String amount) throws Exception {
        String body = "{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\"" + UUID.randomUUID()
                + "\",\"amount\":" + amount + ",\"currency\":\"EGP\",\"description\":\"recovery test\"}";
        String response = mvc.perform(MockMvcRequestBuilders.post("/api/v1/transactions/transfers")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.teller("BR001")))
                        .header("Idempotency-Key", "recovery-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private String statusOf(String id) {
        return jdbc.queryForObject("select status from transactions where id = ?::uuid", String.class, id);
    }
}
