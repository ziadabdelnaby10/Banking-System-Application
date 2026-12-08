package org.bank.account;

import com.jayway.jsonpath.JsonPath;
import org.bank.account.service.AccountStatusWorkflow;
import org.bank.account.service.ApprovalGateway;
import org.bank.account.support.TestIdentity;
import org.bank.account.support.TestUser;
import org.bank.common.dto.dto.ApprovalDecision;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Maker-checker for freeze/unfreeze/close with {@code bank.account.approval.enabled=true} and a stubbed Approval service. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "bank.account.approval.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountApprovalIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16-alpine");

    @DynamicPropertySource
    static void identityPublicKeys(DynamicPropertyRegistry registry) {
        registry.add("bank.security.jwt.jwk-set-uri", TestIdentity.get()::jwkSetUri);
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountStatusWorkflow workflow;
    @MockitoBean ApprovalGateway gateway;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser manager = TestUser.manager("BR001");

    @Test
    void freezeIsPendingUntilApprovedThenApplied() throws Exception {
        String accountId = openAccount();
        UUID taskId = UUID.randomUUID();
        when(gateway.submit(any())).thenReturn(taskId);

        freeze(accountId, "Fraud review")
                .andExpect(status().isAccepted())
                .andExpect(header().string("X-Approval-Task-Id", taskId.toString()))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        assertThat(statusOf(accountId)).isEqualTo("ACTIVE");
        assertThat(requestState(taskId)).isEqualTo("PENDING");

        workflow.onDecision("approval.approved", decision(taskId, accountId, ApprovalAction.FREEZE, ApprovalStatus.APPROVED));

        assertThat(statusOf(accountId)).isEqualTo("FROZEN");
        assertThat(requestState(taskId)).isEqualTo("APPLIED");
        Integer events = jdbc.queryForObject("select count(*) from outbox_events where aggregate_id = ?::uuid "
                + "and event_type = 'account.status-changed'", Integer.class, accountId);
        assertThat(events).isEqualTo(1);

        // Redelivery changes nothing.
        workflow.onDecision("approval.approved", decision(taskId, accountId, ApprovalAction.FREEZE, ApprovalStatus.APPROVED));
        Integer after = jdbc.queryForObject("select count(*) from outbox_events where aggregate_id = ?::uuid "
                + "and event_type = 'account.status-changed'", Integer.class, accountId);
        assertThat(after).isEqualTo(1);
    }

    @Test
    void submitsAnAccountFreezePolicyTask() throws Exception {
        String accountId = openAccount();
        when(gateway.submit(any())).thenReturn(UUID.randomUUID());

        freeze(accountId, "Policy check").andExpect(status().isAccepted());

        org.mockito.ArgumentCaptor<CreateApprovalTaskRequest> captor = org.mockito.ArgumentCaptor.forClass(CreateApprovalTaskRequest.class);
        verify(gateway).submit(captor.capture());
        assertThat(captor.getValue().policyCode()).isEqualTo("ACCOUNT_FREEZE");
        assertThat(captor.getValue().entityId()).isEqualTo(UUID.fromString(accountId));
        assertThat(captor.getValue().action()).isEqualTo(ApprovalAction.FREEZE);
    }

    @Test
    void aSecondRequestWhilePendingIsRefused() throws Exception {
        String accountId = openAccount();
        when(gateway.submit(any())).thenReturn(UUID.randomUUID());

        freeze(accountId, "first").andExpect(status().isAccepted());
        freeze(accountId, "second").andExpect(status().isConflict());
    }

    @Test
    void anOrphanPendingTaskOfTheSameMakerIsAdoptedOnRetry() throws Exception {
        String accountId = openAccount();
        UUID orphan = UUID.randomUUID();
        when(gateway.submit(any())).thenThrow(new org.bank.common.exception.DuplicateResourceException("pending exists"));
        when(gateway.findPendingTask(any(), any(), any(), any())).thenReturn(java.util.Optional.of(orphan));

        freeze(accountId, "retry after lost response").andExpect(status().isAccepted());

        assertThat(requestState(orphan)).isEqualTo("PENDING");
    }

    @Test
    void aPendingTaskOfSomeoneElseStillGivesConflict() throws Exception {
        String accountId = openAccount();
        when(gateway.submit(any())).thenThrow(new org.bank.common.exception.DuplicateResourceException("pending exists"));
        when(gateway.findPendingTask(any(), any(), any(), any())).thenReturn(java.util.Optional.empty());

        freeze(accountId, "blocked").andExpect(status().isConflict());
    }

    @Test
    void rejectedAndCancelledDecisionsLeaveTheAccountUnchanged() throws Exception {
        String rejectedAccount = openAccount();
        UUID rejectedTask = UUID.randomUUID();
        when(gateway.submit(any())).thenReturn(rejectedTask);
        freeze(rejectedAccount, "to be rejected").andExpect(status().isAccepted());
        workflow.onDecision("approval.rejected", decision(rejectedTask, rejectedAccount, ApprovalAction.FREEZE, ApprovalStatus.REJECTED));
        assertThat(statusOf(rejectedAccount)).isEqualTo("ACTIVE");
        assertThat(requestState(rejectedTask)).isEqualTo("REJECTED");

        String cancelledAccount = openAccount();
        UUID cancelledTask = UUID.randomUUID();
        when(gateway.submit(any())).thenReturn(cancelledTask);
        freeze(cancelledAccount, "to be cancelled").andExpect(status().isAccepted());
        workflow.onDecision("approval.cancelled", decision(cancelledTask, cancelledAccount, ApprovalAction.FREEZE, ApprovalStatus.CANCELLED));
        assertThat(statusOf(cancelledAccount)).isEqualTo("ACTIVE");
        assertThat(requestState(cancelledTask)).isEqualTo("CANCELLED");
    }

    @Test
    void anApprovalThatIsNoLongerApplicableBecomesFailed() throws Exception {
        String accountId = openAccount();
        UUID taskId = UUID.randomUUID();
        when(gateway.submit(any())).thenReturn(taskId);
        freeze(accountId, "will go stale").andExpect(status().isAccepted());
        jdbc.update("update accounts set status = 'CLOSED', closed_at = now() where id = ?::uuid", accountId);

        workflow.onDecision("approval.approved", decision(taskId, accountId, ApprovalAction.FREEZE, ApprovalStatus.APPROVED));

        assertThat(requestState(taskId)).isEqualTo("FAILED");
        assertThat(statusOf(accountId)).isEqualTo("CLOSED");
    }

    @Test
    void decisionsForUnknownTasksAreIgnored() {
        UUID unknown = UUID.randomUUID();
        workflow.onDecision("approval.approved", decision(unknown, UUID.randomUUID().toString(), ApprovalAction.FREEZE, ApprovalStatus.APPROVED));
        Integer rows = jdbc.queryForObject("select count(*) from account_status_requests where approval_task_id = ?::uuid",
                Integer.class, unknown.toString());
        assertThat(rows).isZero();
    }

    @Test
    void anImpossibleChangeIsRefusedBeforeTheApprovalServiceIsCalled() throws Exception {
        String accountId = openAccount();
        mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts/" + accountId + "/unfreeze")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(manager))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"not frozen\"}"))
                .andExpect(status().is4xxClientError());
        org.mockito.Mockito.verifyNoInteractions(gateway);
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions freeze(String accountId, String reason) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts/" + accountId + "/freeze")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(manager))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}"));
    }

    private String openAccount() throws Exception {
        String body = "{\"customerId\":\"" + UUID.randomUUID() + "\",\"productCode\":\"SAVINGS_STD\",\"currency\":\"EGP\","
                + "\"branchCode\":\"BR001\"}";
        String json = mvc.perform(MockMvcRequestBuilders.post("/api/v1/accounts")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.teller("BR001")))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(json, "$.id");
    }

    private String statusOf(String accountId) {
        return jdbc.queryForObject("select status from accounts where id = ?::uuid", String.class, accountId);
    }

    private String requestState(UUID taskId) {
        return jdbc.queryForObject("select state from account_status_requests where approval_task_id = ?::uuid",
                String.class, taskId.toString());
    }

    private ApprovalDecision decision(UUID taskId, String accountId, ApprovalAction action, ApprovalStatus status) {
        return new ApprovalDecision(taskId, ApprovalEntityType.ACCOUNT, UUID.fromString(accountId), action, status,
                manager.id(), UUID.randomUUID(), "decided in test");
    }
}
