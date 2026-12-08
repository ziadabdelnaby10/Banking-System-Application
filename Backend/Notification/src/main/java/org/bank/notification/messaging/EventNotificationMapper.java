package org.bank.notification.messaging;

import org.bank.common.dto.request.SendNotificationRequest;
import org.bank.common.messaging.EventEnvelope;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Decides which domain events produce a notification and fills the seeded template parameters. Events carry ids
 * only (no contact details), so alerts go to the configured operations mailbox; customer-facing mail needs a contact
 * lookup first (service-gaps N5). Events not listed here are ignored.
 */
@Component
public class EventNotificationMapper {

    private static final java.util.Set<String> CUSTOMER_EVENTS = java.util.Set.of(
            "account.opened", "account.status-changed", "customer.status-changed", "customer.kyc-reviewed");

    /** The idempotency key of a notification created for an event; redelivery finds the first one. */
    static String externalIdOf(EventEnvelope event) {
        return "evt:" + event.eventId();
    }

    public Optional<SendNotificationRequest> toRequest(EventEnvelope event, String recipient) {
        JsonNode payload = event.payload();
        if (payload == null || !payload.isObject()) {
            return Optional.empty();
        }
        if ("identity.mfa-code-issued".equals(event.eventType())) {
            return mfaCode(event, payload);
        }
        Map<String, String> params = new LinkedHashMap<>();
        String templateCode;
        switch (event.eventType()) {
            case "approval.approved", "approval.rejected" -> {
                templateCode = "APPROVAL_DECISION";
                params.put("reference", text(payload, "approvalId"));
                params.put("decision", event.eventType().endsWith("approved") ? "approved" : "rejected");
            }
            case "transaction.posted" -> {
                templateCode = "TRANSACTION_POSTED";
                params.put("reference", text(payload, "txnRef"));
                // Ledger accounts are referenced by id here; the event carries no account number.
                String account = payload.hasNonNull("toAccountId") ? text(payload, "toAccountId")
                        : text(payload, "fromAccountId");
                params.put("accountNumber", account);
            }
            case "approval.expired" -> {
                templateCode = "APPROVAL_EXPIRED";
                params.put("reference", text(payload, "approvalId"));
            }
            case "transaction.failed" -> {
                templateCode = "TRANSACTION_FAILED";
                params.put("reference", text(payload, "txnRef"));
            }
            default -> {
                return Optional.empty();
            }
        }
        if (params.containsValue("")) {
            throw new IllegalArgumentException("Event " + event.eventId() + " (" + event.eventType()
                    .toLowerCase(Locale.ROOT) + ") lacks a field required by template " + templateCode);
        }
        return Optional.of(new SendNotificationRequest(null, templateCode, recipient, null, null, params,
                externalIdOf(event), branchOf(payload)));
    }

    /** The customer an event is addressed to, for event types that are mailed to the customer; empty otherwise. */
    public Optional<java.util.UUID> customerOf(EventEnvelope event) {
        JsonNode payload = event.payload();
        if (payload == null || !payload.isObject() || !CUSTOMER_EVENTS.contains(event.eventType())) {
            return Optional.empty();
        }
        try {
            return Optional.of(java.util.UUID.fromString(text(payload, "customerId")));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /** The notification for a customer-addressed event, mailed to {@code email} (from the Customer contact lookup). */
    public SendNotificationRequest toCustomerRequest(EventEnvelope event, String email) {
        JsonNode payload = event.payload();
        Map<String, String> params = new LinkedHashMap<>();
        String templateCode = switch (event.eventType()) {
            case "account.opened" -> {
                params.put("accountNumber", text(payload, "accountNo"));
                yield "ACCOUNT_OPENED";
            }
            case "account.status-changed" -> {
                params.put("accountNumber", text(payload, "accountNo"));
                params.put("status", text(payload, "toStatus"));
                yield "ACCOUNT_STATUS_CHANGED";
            }
            case "customer.status-changed" -> {
                params.put("status", text(payload, "toStatus"));
                yield "CUSTOMER_STATUS_CHANGED";
            }
            case "customer.kyc-reviewed" -> {
                params.put("decision", text(payload, "decision").toLowerCase(Locale.ROOT));
                yield "KYC_REVIEWED";
            }
            default -> throw new IllegalArgumentException("Not a customer event: " + event.eventType());
        };
        if (params.containsValue("")) {
            throw new IllegalArgumentException("Event " + event.eventId() + " lacks a field required by template " + templateCode);
        }
        return new SendNotificationRequest(null, templateCode, email, null, null, params, externalIdOf(event), branchOf(payload));
    }

    /**
     * One-time sign-in code: mailed to the user's own address from the event (a staff member, not a customer). A code
     * that has already expired is dropped; there is nothing useful to send and the user can request a new one.
     */
    private Optional<SendNotificationRequest> mfaCode(EventEnvelope event, JsonNode payload) {
        String email = text(payload, "email");
        String code = text(payload, "code");
        String minutes = text(payload, "minutes");
        if (email.isEmpty() || code.isEmpty() || minutes.isEmpty()) {
            throw new IllegalArgumentException("Event " + event.eventId() + " lacks a field required by template MFA_CODE");
        }
        String expiresAt = text(payload, "expiresAt");
        if (!expiresAt.isEmpty() && java.time.Instant.parse(expiresAt).isBefore(java.time.Instant.now())) {
            return Optional.empty();
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("code", code);
        params.put("minutes", minutes);
        return Optional.of(new SendNotificationRequest(null, "MFA_CODE", email, null, null, params, externalIdOf(event), null));
    }

    /** The branch the event names, or null; an over-long or non-text value is ignored rather than failing the event. */
    private static String branchOf(JsonNode payload) {
        JsonNode value = payload.get("branchCode");
        if (value == null || !value.isTextual()) {
            return null;
        }
        String branch = value.asText().trim().toUpperCase(Locale.ROOT);
        return branch.isEmpty() || branch.length() > 20 ? null : branch;
    }

    private static String text(JsonNode payload, String field) {
        JsonNode value = payload.get(field);
        return value == null || value.isNull() ? "" : value.asString();
    }
}
