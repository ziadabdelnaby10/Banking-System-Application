package org.bank.notification.messaging;

import org.bank.common.messaging.EventEnvelope;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventNotificationMapperTest {

    private static final String OPS = "ops@bank.test";
    private final JsonMapper json = JsonMapper.builder().build();
    private final EventNotificationMapper mapper = new EventNotificationMapper();

    @Test
    void anApprovalDecisionBecomesAnApprovalDecisionAlert() {
        UUID approvalId = UUID.randomUUID();
        EventEnvelope event = event("approval.rejected", "{\"approvalId\":\"" + approvalId + "\"}");

        var request = mapper.toRequest(event, OPS).orElseThrow();

        assertEquals("APPROVAL_DECISION", request.templateCode());
        assertEquals(OPS, request.recipient());
        assertEquals("rejected", request.params().get("decision"));
        assertEquals(approvalId.toString(), request.params().get("reference"));
        assertEquals("evt:" + event.eventId(), request.externalId());
    }

    @Test
    void aPostedTransactionUsesTheDestinationAccountOtherwiseTheSource() {
        UUID from = UUID.randomUUID();
        UUID to = UUID.randomUUID();
        var transfer = mapper.toRequest(event("transaction.posted",
                "{\"txnRef\":\"T-1\",\"fromAccountId\":\"" + from + "\",\"toAccountId\":\"" + to + "\"}"), OPS)
                .orElseThrow();
        var withdrawal = mapper.toRequest(event("transaction.posted",
                "{\"txnRef\":\"T-2\",\"fromAccountId\":\"" + from + "\",\"toAccountId\":null}"), OPS).orElseThrow();

        assertEquals("TRANSACTION_POSTED", transfer.templateCode());
        assertEquals(to.toString(), transfer.params().get("accountNumber"));
        assertEquals(from.toString(), withdrawal.params().get("accountNumber"));
    }

    @Test
    void anMfaCodeIsMailedToTheAddressInTheEventNotToOps() {
        String expires = Instant.now().plusSeconds(300).toString();
        var request = mapper.toRequest(event("identity.mfa-code-issued", "{\"email\":\"a@bank.test\",\"code\":\"123456\","
                + "\"minutes\":5,\"expiresAt\":\"" + expires + "\"}"), OPS).orElseThrow();

        assertEquals("MFA_CODE", request.templateCode());
        assertEquals("a@bank.test", request.recipient());
        assertEquals("123456", request.params().get("code"));
        assertEquals("5", request.params().get("minutes"));
    }

    @Test
    void anExpiredMfaCodeIsDropped() {
        String expired = Instant.now().minusSeconds(60).toString();
        assertTrue(mapper.toRequest(event("identity.mfa-code-issued", "{\"email\":\"a@bank.test\",\"code\":\"1\","
                + "\"minutes\":5,\"expiresAt\":\"" + expired + "\"}"), OPS).isEmpty());
    }

    @Test
    void otherEventsAreIgnored() {
        assertTrue(mapper.toRequest(event("account.status-changed", "{\"accountNo\":\"A1\"}"), OPS).isEmpty());
        assertTrue(mapper.toRequest(event("approval.created", "{\"approvalId\":\"x\"}"), OPS).isEmpty());
    }

    @Test
    void aPayloadMissingATemplateFieldIsRejectedSoItCanBeDeadLettered() {
        assertThrows(IllegalArgumentException.class,
                () -> mapper.toRequest(event("transaction.posted", "{\"fromAccountId\":\"a\"}"), OPS));
    }

    @Test
    void customerEventsAreAddressedToACustomerAndMapToTheirTemplates() {
        UUID customerId = UUID.randomUUID();
        var opened = event("account.opened", "{\"customerId\":\"" + customerId + "\",\"accountNo\":\"A1\",\"branchCode\":\"b1\"}");
        var frozen = event("account.status-changed", "{\"customerId\":\"" + customerId + "\",\"accountNo\":\"A1\",\"toStatus\":\"FROZEN\"}");
        var kyc = event("customer.kyc-reviewed", "{\"customerId\":\"" + customerId + "\",\"decision\":\"APPROVED\"}");

        assertEquals(customerId, mapper.customerOf(opened).orElseThrow());
        assertEquals("ACCOUNT_OPENED", mapper.toCustomerRequest(opened, "c@x.test").templateCode());
        assertEquals("B1", mapper.toCustomerRequest(opened, "c@x.test").branchCode());
        assertEquals("FROZEN", mapper.toCustomerRequest(frozen, "c@x.test").params().get("status"));
        assertEquals("approved", mapper.toCustomerRequest(kyc, "c@x.test").params().get("decision"));
        assertEquals("c@x.test", mapper.toCustomerRequest(kyc, "c@x.test").recipient());
    }

    @Test
    void anAccountStatusEventWithoutACustomerIsNotMailedToAnyone() {
        assertTrue(mapper.customerOf(event("account.status-changed", "{\"accountNo\":\"A1\"}")).isEmpty());
    }

    @Test
    void expiredApprovalsAndFailedTransactionsAlertOps() {
        var expired = mapper.toRequest(event("approval.expired", "{\"approvalId\":\"ap-1\"}"), OPS).orElseThrow();
        var failed = mapper.toRequest(event("transaction.failed", "{\"txnRef\":\"T-9\"}"), OPS).orElseThrow();

        assertEquals("APPROVAL_EXPIRED", expired.templateCode());
        assertEquals(OPS, expired.recipient());
        assertEquals("TRANSACTION_FAILED", failed.templateCode());
        assertEquals("T-9", failed.params().get("reference"));
    }

    private EventEnvelope event(String type, String payload) {
        return new EventEnvelope(UUID.randomUUID(), type, "X", UUID.randomUUID(), Instant.now(), "corr", 1,
                json.readTree(payload));
    }
}
