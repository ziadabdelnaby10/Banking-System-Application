package org.bank.transaction;

import com.jayway.jsonpath.JsonPath;
import org.bank.common.dto.dto.AccountInfo;
import org.bank.common.dto.dto.ApprovalDecision;
import org.bank.common.dto.enums.AccountStatus;
import org.bank.common.dto.enums.ApprovalAction;
import org.bank.common.dto.enums.ApprovalEntityType;
import org.bank.common.dto.enums.ApprovalStatus;
import org.bank.common.dto.enums.JournalBatchStatus;
import org.bank.common.dto.request.CreateApprovalTaskRequest;
import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.dto.response.JournalBatchResponse;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.transaction.service.AccountGateway;
import org.bank.transaction.service.ApprovalGateway;
import org.bank.transaction.service.LedgerGateway;
import org.bank.transaction.service.TransactionApprovalFlow;
import org.bank.transaction.support.TestIdentity;
import org.bank.transaction.support.TestUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Maker-checker through the Approval service ({@code bank.transaction.approval.enabled=true}) with a stubbed gateway. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(properties = "bank.transaction.approval.enabled=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionApprovalIntegrationTest {

    private static final String BASE = "/api/v1/transactions";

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
    @Autowired TransactionApprovalFlow flow;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser teller = TestUser.teller("BR001");
    private final TestUser manager = TestUser.manager("BR001");

    @BeforeEach
    void healthyCollaborators() {
        when(accounts.find(any())).thenAnswer(call -> new AccountInfo(call.getArgument(0), "BR001", "EGP", AccountStatus.ACTIVE));
        when(ledger.post(any())).thenAnswer(call -> posted(call.getArgument(0)));
    }

    @Test
    void aHighValueTransferWaitsForApprovalThenPostsOnce() throws Exception {
        UUID taskId = UUID.randomUUID();
        when(approvals.submit(any())).thenReturn(taskId);

        String id = createTransfer("60000.00").andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andReturn().getResponse().getContentAsString().transform(body -> JsonPath.read(body, "$.id"));

        ArgumentCaptor<CreateApprovalTaskRequest> captor = ArgumentCaptor.forClass(CreateApprovalTaskRequest.class);
        verify(approvals).submit(captor.capture());
        assertThat(captor.getValue().policyCode()).isEqualTo("HIGH_VALUE_TRANSFER");
        assertThat(captor.getValue().action()).isEqualTo(ApprovalAction.POST_TRANSACTION);
        assertThat(captor.getValue().entityId()).isEqualTo(UUID.fromString(id));
        assertThat(captor.getValue().amount()).isEqualByComparingTo("60000.00");
        assertThat(captor.getValue().currency()).isEqualTo("EGP");
        assertThat(approvalTaskOf(id)).isEqualTo(taskId);
        verify(ledger, never()).post(any());

        flow.onDecision("approval.approved", decision(taskId, id, ApprovalAction.POST_TRANSACTION, ApprovalStatus.APPROVED));
        assertThat(statusOf(id)).isEqualTo("POSTED");
        verify(ledger, times(1)).post(any());

        // A redelivery changes nothing and does not post again.
        flow.onDecision("approval.approved", decision(taskId, id, ApprovalAction.POST_TRANSACTION, ApprovalStatus.APPROVED));
        assertThat(statusOf(id)).isEqualTo("POSTED");
        verify(ledger, times(1)).post(any());
    }

    @Test
    void aSmallTransferIsPostedWithoutTheApprovalService() throws Exception {
        createTransfer("100.00").andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("POSTED"));

        verifyNoInteractions(approvals);
    }

    @Test
    void rejectedAndCancelledDecisionsCloseTheTransactionWithoutPosting() throws Exception {
        UUID rejectedTask = UUID.randomUUID();
        when(approvals.submit(any())).thenReturn(rejectedTask);
        String rejected = idOf(createTransfer("70000.00"));
        flow.onDecision("approval.rejected", decision(rejectedTask, rejected, ApprovalAction.POST_TRANSACTION, ApprovalStatus.REJECTED));
        assertThat(statusOf(rejected)).isEqualTo("REJECTED");

        UUID cancelledTask = UUID.randomUUID();
        when(approvals.submit(any())).thenReturn(cancelledTask);
        String cancelled = idOf(createTransfer("80000.00"));
        flow.onDecision("approval.cancelled", decision(cancelledTask, cancelled, ApprovalAction.POST_TRANSACTION, ApprovalStatus.CANCELLED));
        assertThat(statusOf(cancelled)).isEqualTo("REJECTED");

        verify(ledger, never()).post(any());
    }

    @Test
    void aTransactionWhoseTaskCannotBeCreatedIsClosedNotLeftWaiting() throws Exception {
        when(approvals.submit(any())).thenThrow(new GatewayUnavailableException("Approval service"));

        createTransfer("90000.00").andExpect(status().is5xxServerError());

        String status = jdbc.queryForObject("select status from transactions where created_by = ?::uuid and amount = 90000.00",
                String.class, teller.id().toString());
        assertThat(status).isEqualTo("REJECTED");
    }

    @Test
    void aReversalIsSubmittedUnderTheReversalPolicyWithoutAnAmount() throws Exception {
        String original = JsonPath.read(send(MockMvcRequestBuilders.post(BASE + "/deposits").header("Idempotency-Key", "key-" + UUID.randomUUID()), teller,
                        "{\"accountId\":\"" + UUID.randomUUID() + "\",\"amount\":10.00,\"currency\":\"EGP\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("POSTED"))
                .andReturn().getResponse().getContentAsString(), "$.id");
        UUID taskId = UUID.randomUUID();
        when(approvals.submit(any())).thenReturn(taskId);

        send(MockMvcRequestBuilders.post(BASE + "/" + original + "/reverse").header("Idempotency-Key", "key-" + UUID.randomUUID()),
                teller, "{\"reason\":\"Customer dispute\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));

        ArgumentCaptor<CreateApprovalTaskRequest> captor = ArgumentCaptor.forClass(CreateApprovalTaskRequest.class);
        verify(approvals).submit(captor.capture());
        assertThat(captor.getValue().policyCode()).isEqualTo("TRANSACTION_REVERSAL");
        assertThat(captor.getValue().action()).isEqualTo(ApprovalAction.REVERSE_TRANSACTION);
        assertThat(captor.getValue().amount()).isNull();
    }

    @Test
    void theLocalDecisionEndpointsAreRefusedWhileApprovalIsInCharge() throws Exception {
        when(approvals.submit(any())).thenReturn(UUID.randomUUID());
        String id = idOf(createTransfer("65000.00"));

        send(MockMvcRequestBuilders.post(BASE + "/" + id + "/approve"), manager, "{\"reason\":\"looks fine\"}")
                .andExpect(status().is4xxClientError());
        send(MockMvcRequestBuilders.post(BASE + "/" + id + "/reject"), manager, "{\"reason\":\"looks wrong\"}")
                .andExpect(status().is4xxClientError());
        assertThat(statusOf(id)).isEqualTo("PENDING_APPROVAL");
    }

    @Test
    void decisionsForUnknownTasksAreIgnored() {
        flow.onDecision("approval.approved", decision(UUID.randomUUID(), UUID.randomUUID().toString(),
                ApprovalAction.POST_TRANSACTION, ApprovalStatus.APPROVED));

        verify(ledger, never()).post(any());
    }

    // ---------------------------------------------------------------- helpers

    private ResultActions createTransfer(String amount) throws Exception {
        String body = "{\"fromAccountId\":\"" + UUID.randomUUID() + "\",\"toAccountId\":\"" + UUID.randomUUID()
                + "\",\"amount\":" + amount + ",\"currency\":\"EGP\",\"description\":\"test\"}";
        return send(MockMvcRequestBuilders.post(BASE + "/transfers").header("Idempotency-Key", "key-" + UUID.randomUUID()),
                teller, body);
    }

    private static String idOf(ResultActions result) throws Exception {
        return JsonPath.read(result.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               TestUser caller, String json) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private String statusOf(String id) {
        return jdbc.queryForObject("select status from transactions where id = ?::uuid", String.class, id);
    }

    private UUID approvalTaskOf(String id) {
        return jdbc.queryForObject("select approval_task_id from transactions where id = ?::uuid", UUID.class, id);
    }

    private ApprovalDecision decision(UUID taskId, String transactionId, ApprovalAction action, ApprovalStatus status) {
        return new ApprovalDecision(taskId, ApprovalEntityType.TRANSACTION, UUID.fromString(transactionId), action, status,
                teller.id(), manager.id(), "decided in test");
    }

    private static JournalBatchResponse posted(PostJournalBatchRequest request) {
        return new JournalBatchResponse(UUID.randomUUID(), request.batchRef(), request.sourceService(), request.sourceEvent(),
                JournalBatchStatus.POSTED, UUID.randomUUID(), OffsetDateTime.now(), List.of());
    }
}
