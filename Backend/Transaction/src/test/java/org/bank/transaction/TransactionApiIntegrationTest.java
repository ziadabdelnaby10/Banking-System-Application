package org.bank.transaction;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManagerFactory;
import org.bank.common.dto.enums.AccountStatus;
import org.bank.common.dto.enums.JournalBatchStatus;
import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.dto.response.JournalBatchResponse;
import org.bank.transaction.service.AccountGateway;
import org.bank.common.dto.dto.AccountInfo;
import org.bank.common.exception.GatewayUnavailableException;
import org.bank.transaction.service.LedgerGateway;
import org.bank.common.exception.LedgerRejectedException;
import org.bank.transaction.support.TestIdentity;
import org.bank.transaction.support.TestUser;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * End-to-end checks of the Transaction service against a real PostgreSQL (Flyway schema, constraints, partial unique
 * index), with requests authenticated by tokens in the format Identity issues. The Account and Ledger services are
 * replaced by mocks of the outbound ports. Skipped when Docker is unavailable.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TransactionApiIntegrationTest {

    private static final UUID CASH = UUID.fromString("00000000-0000-7000-8000-000000000001");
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

    @Autowired MockMvc mvc;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired JdbcTemplate jdbc;

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser teller = TestUser.teller("BR001");
    private final TestUser manager = TestUser.manager("BR001");

    @BeforeEach
    void healthyCollaborators() {
        when(accounts.find(any())).thenAnswer(call -> new AccountInfo(call.getArgument(0), "BR001", "EGP", AccountStatus.ACTIVE));
        when(ledger.post(any())).thenAnswer(call -> posted(call.getArgument(0)));
    }

    // ---------------------------------------------------------------- Security and validation

    @Nested
    class SecurityAndValidation {

        @Test
        void callersWithoutAValidTokenAreRejected() throws Exception {
            mvc.perform(MockMvcRequestBuilders.get(BASE)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
            mvc.perform(MockMvcRequestBuilders.post(BASE + "/deposits")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.forgedTokenFor(teller))
                            .contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        void permissionsGateEachOperation() throws Exception {
            String body = deposit(UUID.randomUUID(), "10.00");

            send(post(BASE + "/deposits"), TestUser.auditor(), body, key()).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
            send(get(BASE), TestUser.auditor()).andExpect(status().isOk());
            send(post(BASE + "/" + UUID.randomUUID() + "/approve"), teller, reason("ok")).andExpect(status().isForbidden());
            send(post(BASE + "/" + UUID.randomUUID() + "/retry"), teller).andExpect(status().isForbidden());
        }

        @Test
        void invalidRequestsAreRejectedWithFieldViolations() throws Exception {
            UUID account = UUID.randomUUID();

            send(post(BASE + "/deposits"), teller, deposit(account, "0.00"), key())
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
            send(post(BASE + "/deposits"), teller, deposit(account, "10.005"), key()).andExpect(status().isUnprocessableContent());
            send(post(BASE + "/deposits"), teller, deposit(account, "10.00").replace("EGP", "egp"), key())
                    .andExpect(status().isUnprocessableContent());
            send(post(BASE + "/deposits"), teller, deposit(account, "10.00"), "short")
                    .andExpect(status().isUnprocessableContent());
            send(post(BASE + "/transfers"), teller, transfer(account, account, "10.00"), key())
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
            verify(ledger, never()).post(any());
        }

        @Test
        void theIdempotencyKeyHeaderIsRequired() throws Exception {
            mvc.perform(MockMvcRequestBuilders.post(BASE + "/deposits")
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(teller))
                            .contentType(MediaType.APPLICATION_JSON).content(deposit(UUID.randomUUID(), "10.00")))
                    .andExpect(status().isBadRequest());
        }

        @Test
        void unusableAccountsAreRefused() throws Exception {
            UUID frozen = UUID.randomUUID();
            UUID unknown = UUID.randomUUID();
            when(accounts.find(frozen)).thenReturn(new AccountInfo(frozen, "BR001", "EGP", AccountStatus.FROZEN));
            when(accounts.find(unknown)).thenThrow(new org.bank.common.exception.ResourceNotFoundException("Account", unknown));
            UUID usd = UUID.randomUUID();
            when(accounts.find(usd)).thenReturn(new AccountInfo(usd, "BR001", "USD", AccountStatus.ACTIVE));

            send(post(BASE + "/deposits"), teller, deposit(frozen, "10.00"), key()).andExpect(status().isUnprocessableContent());
            send(post(BASE + "/deposits"), teller, deposit(unknown, "10.00"), key()).andExpect(status().isNotFound());
            send(post(BASE + "/deposits"), teller, deposit(usd, "10.00"), key()).andExpect(status().isUnprocessableContent());
            verify(ledger, never()).post(any());
        }

        @Test
        void aDownstreamOutageOnValidationIsReportedAs503() throws Exception {
            when(accounts.find(any())).thenThrow(new GatewayUnavailableException("Account service"));

            send(post(BASE + "/deposits"), teller, deposit(UUID.randomUUID(), "10.00"), key())
                    .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));
        }
    }

    // ---------------------------------------------------------------- Creating and posting

    @Nested
    class Posting {

        @Test
        void aSmallTransferIsPostedImmediatelyWithTheTransactionReferenceAsBatchReference() throws Exception {
            UUID from = UUID.randomUUID();
            UUID to = UUID.randomUUID();

            String response = send(post(BASE + "/transfers"), teller, transfer(from, to, "100.00"), key())
                    .andExpect(status().isCreated())
                    .andExpect(header().string("Location", startsWith("http://localhost" + BASE + "/")))
                    .andExpect(jsonPath("$.status").value("POSTED"))
                    .andExpect(jsonPath("$.type").value("TRANSFER"))
                    .andExpect(jsonPath("$.branchCode").value("BR001"))
                    .andExpect(jsonPath("$.ledgerBatchId").isNotEmpty())
                    .andExpect(jsonPath("$.txnRef").value(startsWith("TXN-")))
                    .andReturn().getResponse().getContentAsString();
            String ref = JsonPath.read(response, "$.txnRef");
            String id = JsonPath.read(response, "$.id");

            ArgumentCaptor<PostJournalBatchRequest> batch = ArgumentCaptor.forClass(PostJournalBatchRequest.class);
            verify(ledger).post(batch.capture());
            assertThat(batch.getValue().batchRef()).isEqualTo(ref);
            assertThat(batch.getValue().entries()).extracting(e -> e.accountId() + ":" + e.entryType())
                    .containsExactly(from + ":DEBIT", to + ":CREDIT");

            send(get(BASE + "/" + id + "/history"), teller).andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(3)))
                    .andExpect(jsonPath("$[0].toStatus").value("DRAFT"))
                    .andExpect(jsonPath("$[1].toStatus").value("APPROVED"))
                    .andExpect(jsonPath("$[2].toStatus").value("POSTED"));
            assertThat(outbox(id)).containsExactly("transaction.created", "transaction.approved", "transaction.posted");
        }

        @Test
        void depositsAndWithdrawalsUseTheCashAccountAsTheOtherSide() throws Exception {
            UUID customer = UUID.randomUUID();

            send(post(BASE + "/deposits"), teller, deposit(customer, "40.00"), key()).andExpect(status().isCreated());
            send(post(BASE + "/withdrawals"), teller, withdrawal(customer, "15.00"), key()).andExpect(status().isCreated());

            ArgumentCaptor<PostJournalBatchRequest> batches = ArgumentCaptor.forClass(PostJournalBatchRequest.class);
            verify(ledger, times(2)).post(batches.capture());
            assertThat(batches.getAllValues().get(0).entries()).extracting(e -> e.accountId() + ":" + e.entryType())
                    .containsExactly(CASH + ":DEBIT", customer + ":CREDIT");
            assertThat(batches.getAllValues().get(1).entries()).extracting(e -> e.accountId() + ":" + e.entryType())
                    .containsExactly(customer + ":DEBIT", CASH + ":CREDIT");
        }

        @Test
        void replayingTheSameKeyAndBodyReturnsTheOriginalWithoutPostingAgain() throws Exception {
            String key = key();
            String body = deposit(UUID.randomUUID(), "25.00");

            String first = send(post(BASE + "/deposits"), teller, body, key).andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            send(post(BASE + "/deposits"), teller, body, key).andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value((String) JsonPath.read(first, "$.id")));

            verify(ledger, times(1)).post(any());
        }

        @Test
        void theSameKeyWithADifferentBodyIsAConflict() throws Exception {
            String key = key();
            UUID account = UUID.randomUUID();

            send(post(BASE + "/deposits"), teller, deposit(account, "25.00"), key).andExpect(status().isCreated());
            send(post(BASE + "/deposits"), teller, deposit(account, "26.00"), key).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("DUPLICATE_RESOURCE"));
        }

        @Test
        void keysAreScopedToTheCaller() throws Exception {
            String key = key();
            String body = deposit(UUID.randomUUID(), "25.00");

            send(post(BASE + "/deposits"), teller, body, key).andExpect(status().isCreated());
            send(post(BASE + "/deposits"), TestUser.teller("BR001"), body, key).andExpect(status().isCreated());
        }

        @Test
        void aLedgerRefusalMarksTheTransactionFailedAndItCanBeRetried() throws Exception {
            doThrow(new LedgerRejectedException("The Ledger refused the posting: Insufficient funds")).when(ledger).post(any());

            String id = JsonPath.read(send(post(BASE + "/withdrawals"), teller, withdrawal(UUID.randomUUID(), "30.00"), key())
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("FAILED"))
                    .andExpect(jsonPath("$.failureReason").value(org.hamcrest.Matchers.containsString("Insufficient funds")))
                    .andReturn().getResponse().getContentAsString(), "$.id");

            doAnswer(call -> posted(call.getArgument(0))).when(ledger).post(any());
            send(post(BASE + "/" + id + "/retry"), teller).andExpect(status().isForbidden());
            send(post(BASE + "/" + id + "/retry"), manager).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("POSTED")).andExpect(jsonPath("$.failureReason").doesNotExist());
            send(post(BASE + "/" + id + "/retry"), manager).andExpect(status().isUnprocessableContent());
        }

        @Test
        void aLedgerOutageMarksTheTransactionFailedWithoutLeakingDetails() throws Exception {
            doThrow(new GatewayUnavailableException("Ledger service")).when(ledger).post(any());

            send(post(BASE + "/deposits"), teller, deposit(UUID.randomUUID(), "30.00"), key())
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.status").value("FAILED"))
                    .andExpect(jsonPath("$.failureReason").value("Ledger service is temporarily unavailable"));
        }
    }

    // ---------------------------------------------------------------- Limits

    @Nested
    class Limits {

        @Test
        void thePerTransactionLimitIsEnforced() throws Exception {
            send(post(BASE + "/deposits"), manager, deposit(UUID.randomUUID(), "1000000.01"), key())
                    .andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value("BUSINESS_RULE_VIOLATION"));
        }

        @Test
        void theDailyLimitCountsPendingTransactionsToo() throws Exception {
            UUID account = UUID.randomUUID();
            for (int i = 0; i < 5; i++) {
                send(post(BASE + "/withdrawals"), teller, withdrawal(account, "1000000.00"), key())
                        .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING_APPROVAL"));
            }

            send(post(BASE + "/withdrawals"), teller, withdrawal(account, "1.00"), key())
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("daily limit")));
        }

        @Test
        void concurrentDebitsCannotExceedTheDailyLimit() throws Exception {
            UUID account = UUID.randomUUID();
            // Daily limit is 5,000,000: only 5 of these 8 requests of 1,000,000 fit.
            var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
            try {
                var start = new java.util.concurrent.CountDownLatch(1);
                var results = new java.util.ArrayList<java.util.concurrent.Future<Integer>>();
                for (int i = 0; i < 8; i++) {
                    String body = withdrawal(account, "1000000.00");
                    String idemKey = key();
                    results.add(pool.submit(() -> {
                        start.await();
                        return send(post(BASE + "/withdrawals"), teller, body, idemKey)
                                .andReturn().getResponse().getStatus();
                    }));
                }
                start.countDown();
                int created = 0;
                for (var result : results) {
                    if (result.get(60, java.util.concurrent.TimeUnit.SECONDS) == 201) {
                        created++;
                    }
                }
                org.assertj.core.api.Assertions.assertThat(created).isEqualTo(5);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    // ---------------------------------------------------------------- Maker-checker

    @Nested
    class MakerChecker {

        @Test
        void aLargeTransferWaitsForADifferentCheckerWhoMustGiveAReason() throws Exception {
            String id = pendingTransfer();
            verify(ledger, never()).post(any());

            send(post(BASE + "/" + id + "/approve"), teller, reason("fine")).andExpect(status().isForbidden());
            send(post(BASE + "/" + id + "/approve"), manager, "{}").andExpect(status().isUnprocessableContent());
            send(post(BASE + "/" + id + "/approve"), teller.withPermissions(java.util.Set.of("TRANSACTION_APPROVE")), reason("my own"))
                    .andExpect(status().isUnprocessableContent())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("created it")));

            send(post(BASE + "/" + id + "/approve"), manager, reason("Verified with the customer"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("POSTED"))
                    .andExpect(jsonPath("$.approvedBy").value(manager.id().toString()));
            verify(ledger, times(1)).post(any());

            send(post(BASE + "/" + id + "/approve"), manager, reason("again")).andExpect(status().isUnprocessableContent());
            send(get(BASE + "/" + id + "/history"), manager).andExpect(jsonPath("$[*].toStatus")
                    .value(org.hamcrest.Matchers.contains("DRAFT", "PENDING_APPROVAL", "APPROVED", "POSTED")))
                    .andExpect(jsonPath("$[2].reason").value("Verified with the customer"));
        }

        @Test
        void aRejectedTransactionIsFinalAndNeverPosted() throws Exception {
            String id = pendingTransfer();

            send(post(BASE + "/" + id + "/reject"), manager, reason("Suspicious")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("REJECTED"));
            send(post(BASE + "/" + id + "/approve"), manager, reason("changed my mind")).andExpect(status().isUnprocessableContent());
            verify(ledger, never()).post(any());
        }

        @Test
        void thePendingInboxListsOnlyPendingTransactions() throws Exception {
            String id = pendingTransfer();
            send(post(BASE + "/deposits"), teller, deposit(UUID.randomUUID(), "5.00"), key()).andExpect(status().isCreated());

            send(get(BASE + "?status=PENDING_APPROVAL&size=100"), manager).andExpect(status().isOk())
                    .andExpect(jsonPath("$.content[?(@.id=='" + id + "')]", hasSize(1)))
                    .andExpect(jsonPath("$.content[?(@.status!='PENDING_APPROVAL')]", hasSize(0)));
        }
    }

    // ---------------------------------------------------------------- Reversals

    @Nested
    class Reversals {

        @Test
        void aPostedTransactionCanBeReversedOnceAfterApproval() throws Exception {
            UUID from = UUID.randomUUID();
            UUID to = UUID.randomUUID();
            String original = JsonPath.read(send(post(BASE + "/transfers"), teller, transfer(from, to, "80.00"), key())
                    .andReturn().getResponse().getContentAsString(), "$.id");

            String reversal = JsonPath.read(send(post(BASE + "/" + original + "/reverse"), teller, reason("Wrong beneficiary"), key())
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.type").value("REVERSAL"))
                    .andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                    .andExpect(jsonPath("$.reversalOf").value(original))
                    .andExpect(jsonPath("$.fromAccountId").value(to.toString()))
                    .andExpect(jsonPath("$.toAccountId").value(from.toString()))
                    .andReturn().getResponse().getContentAsString(), "$.id");

            send(post(BASE + "/" + original + "/reverse"), teller, reason("Again"), key())
                    .andExpect(status().isConflict());

            send(post(BASE + "/" + reversal + "/approve"), manager, reason("Confirmed")).andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("POSTED"));
            send(post(BASE + "/" + reversal + "/reverse"), teller, reason("no"), key()).andExpect(status().isUnprocessableContent());
        }

        @Test
        void onlyPostedTransactionsCanBeReversed() throws Exception {
            String pending = pendingTransfer();

            send(post(BASE + "/" + pending + "/reverse"), teller, reason("too early"), key())
                    .andExpect(status().isUnprocessableContent());
        }

        @Test
        void aRejectedReversalCanBeRequestedAgain() throws Exception {
            String original = JsonPath.read(send(post(BASE + "/deposits"), teller, deposit(UUID.randomUUID(), "20.00"), key())
                    .andReturn().getResponse().getContentAsString(), "$.id");
            String first = JsonPath.read(send(post(BASE + "/" + original + "/reverse"), teller, reason("mistake"), key())
                    .andReturn().getResponse().getContentAsString(), "$.id");
            send(post(BASE + "/" + first + "/reject"), manager, reason("not a mistake")).andExpect(status().isOk());

            send(post(BASE + "/" + original + "/reverse"), teller, reason("really a mistake"), key()).andExpect(status().isCreated());
        }
    }

    // ---------------------------------------------------------------- Branch scoping and queries

    @Nested
    class BranchScopingAndQueries {

        @Test
        void otherBranchesCannotSeeATransactionButAuditorsCan() throws Exception {
            String id = JsonPath.read(send(post(BASE + "/deposits"), teller, deposit(UUID.randomUUID(), "12.00"), key())
                    .andReturn().getResponse().getContentAsString(), "$.id");

            send(get(BASE + "/" + id), TestUser.teller("BR002")).andExpect(status().isNotFound());
            send(get(BASE + "/" + id + "/history"), TestUser.teller("BR002")).andExpect(status().isNotFound());
            send(post(BASE + "/" + id + "/reverse"), TestUser.teller("BR002"), reason("x"), key()).andExpect(status().isNotFound());
            send(get(BASE + "/" + id), TestUser.auditor()).andExpect(status().isOk());
            send(get(BASE + "?size=100"), TestUser.teller("BR002")).andExpect(jsonPath("$.content[?(@.id=='" + id + "')]", hasSize(0)));
        }

        @Test
        void listingFiltersByAccountAndRejectsUnsupportedSorts() throws Exception {
            UUID account = UUID.randomUUID();
            send(post(BASE + "/deposits"), teller, deposit(account, "11.00"), key()).andExpect(status().isCreated());
            send(post(BASE + "/withdrawals"), teller, withdrawal(account, "5.00"), key()).andExpect(status().isCreated());

            send(get(BASE + "?accountId=" + account), teller).andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(2))
                    .andExpect(jsonPath("$.content[0].type").value("WITHDRAWAL"));
            send(get(BASE + "?sort=correlationId"), teller).andExpect(status().isBadRequest());
            send(get(BASE + "?from=2030-01-01T00:00:00Z&to=2029-01-01T00:00:00Z"), teller).andExpect(status().isBadRequest());
        }

        @Test
        void listingUsesAConstantNumberOfStatements() throws Exception {
            for (int i = 0; i < 5; i++) {
                send(post(BASE + "/deposits"), teller, deposit(UUID.randomUUID(), "3.00"), key());
            }
            Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

            statistics.clear();
            send(get(BASE + "?size=3"), teller).andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(3)));

            // One page query and one count query, however many rows are returned.
            assertThat(statistics.getPrepareStatementCount()).isLessThanOrEqualTo(2);
        }

        @Test
        void unknownTransactionsAre404() throws Exception {
            send(get(BASE + "/" + UUID.randomUUID()), manager).andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        }
    }

    // ---------------------------------------------------------------- helpers

    private String pendingTransfer() throws Exception {
        String response = send(post(BASE + "/transfers"), teller, transfer(UUID.randomUUID(), UUID.randomUUID(), "60000.00"), key())
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("PENDING_APPROVAL"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.id");
    }

    private List<String> outbox(String transactionId) {
        return jdbc.queryForList("select event_type from outbox_events where aggregate_id = ?::uuid order by created_at, id",
                String.class, transactionId);
    }

    private static JournalBatchResponse posted(PostJournalBatchRequest request) {
        return new JournalBatchResponse(UUID.randomUUID(), request.batchRef(), request.sourceService(), request.sourceEvent(),
                JournalBatchStatus.POSTED, UUID.randomUUID(), OffsetDateTime.now(), List.of());
    }

    private static String key() {
        return "key-" + UUID.randomUUID();
    }

    private static String transfer(UUID from, UUID to, String amount) {
        return """
                {"fromAccountId":"%s","toAccountId":"%s","amount":%s,"currency":"EGP","description":"test"}"""
                .formatted(from, to, amount);
    }

    private static String deposit(UUID account, String amount) {
        return """
                {"accountId":"%s","amount":%s,"currency":"EGP"}""".formatted(account, amount);
    }

    private static String withdrawal(UUID account, String amount) {
        return deposit(account, amount);
    }

    private static String reason(String text) {
        return "{\"reason\":\"" + text + "\"}";
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser caller) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller)));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser caller, String json) throws Exception {
        return mvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller))
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, TestUser caller, String json, String idempotencyKey)
            throws Exception {
        return send(request.header("Idempotency-Key", idempotencyKey), caller, json);
    }

    private static MockHttpServletRequestBuilder get(String url) {
        return MockMvcRequestBuilders.get(url);
    }

    private static MockHttpServletRequestBuilder post(String url) {
        return MockMvcRequestBuilders.post(url);
    }
}
