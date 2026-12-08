package org.bank.transaction;

import com.jayway.jsonpath.JsonPath;
import org.bank.common.dto.dto.AccountInfo;
import org.bank.common.dto.enums.AccountStatus;
import org.bank.common.dto.enums.JournalBatchStatus;
import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.dto.response.JournalBatchResponse;
import org.bank.transaction.service.AccountGateway;
import org.bank.transaction.service.LedgerGateway;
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
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The service-to-service facts lookup Approval uses to verify a submitted transaction. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class InternalTransactionApiIntegrationTest {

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

    private final TestIdentity identity = TestIdentity.get();
    private final TestUser service = TestUser.admin().withPermissions(Set.of("TRANSACTION_LOOKUP"));

    @BeforeEach
    void healthyAccounts() {
        when(accounts.find(any())).thenAnswer(call -> new AccountInfo(call.getArgument(0), "BR001", "EGP", AccountStatus.ACTIVE));
        when(ledger.post(any())).thenAnswer(call -> {
            PostJournalBatchRequest request = call.getArgument(0);
            return new JournalBatchResponse(UUID.randomUUID(), request.batchRef(), request.sourceService(),
                    request.sourceEvent(), JournalBatchStatus.POSTED, UUID.randomUUID(), OffsetDateTime.now(), List.of());
        });
    }

    @Test
    void aServiceTokenWithTheLookupPermissionSeesBranchAndAmount() throws Exception {
        String id = deposit("25.50");

        facts(id, service).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.branchCode").value("BR001"))
                .andExpect(jsonPath("$.amount").value(25.50))
                .andExpect(jsonPath("$.currency").value("EGP"));
    }

    @Test
    void callersWithoutTheLookupPermissionAreForbidden() throws Exception {
        String id = deposit("10.00");

        facts(id, TestUser.admin()).andExpect(status().isForbidden());
    }

    @Test
    void anUnknownTransactionIsNotFound() throws Exception {
        facts(UUID.randomUUID().toString(), service).andExpect(status().isNotFound());
    }

    private ResultActions facts(String id, TestUser caller) throws Exception {
        return mvc.perform(MockMvcRequestBuilders.get("/internal/v1/transactions/" + id + "/facts")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(caller)));
    }

    private String deposit(String amount) throws Exception {
        String body = mvc.perform(MockMvcRequestBuilders.post("/api/v1/transactions/deposits")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + identity.tokenFor(TestUser.teller("BR001")))
                        .header("Idempotency-Key", "key-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accountId\":\"" + UUID.randomUUID() + "\",\"amount\":" + amount + ",\"currency\":\"EGP\"}"))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.id");
    }
}
