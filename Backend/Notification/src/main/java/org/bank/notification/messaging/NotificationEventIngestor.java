package org.bank.notification.messaging;

import lombok.extern.slf4j.Slf4j;
import org.bank.common.messaging.EventEnvelope;
import org.bank.notification.service.NotificationService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Queues a notification for a domain event. Idempotent: the event id is the notification's {@code externalId}, so a
 * redelivered event returns the first notification instead of queueing a second email.
 */
@Slf4j
@Service
public class NotificationEventIngestor {

    private final NotificationService notifications;
    private final EventNotificationMapper mapper;
    private final JsonMapper jsonMapper;
    private final String recipient;
    private final org.bank.notification.client.CustomerContactGateway contacts;

    public NotificationEventIngestor(NotificationService notifications, EventNotificationMapper mapper,
                                     JsonMapper jsonMapper,
                                     @Value("${bank.notification.events.recipient:}") String recipient,
                                     java.util.Optional<org.bank.notification.client.CustomerContactGateway> contacts) {
        this.contacts = contacts.orElse(null);
        this.notifications = notifications;
        this.mapper = mapper;
        this.jsonMapper = jsonMapper;
        this.recipient = recipient;
    }

    /** @return true when a new notification was queued; false when the event is ignored or already handled */
    public boolean ingest(String message) {
        EventEnvelope event = jsonMapper.readValue(message, EventEnvelope.class);
        var customerId = mapper.customerOf(event);
        if (customerId.isPresent()) {
            return ingestForCustomer(event, customerId.get());
        }
        // Events addressed to a person carry their own address; only ops alerts need the shared mailbox.
        boolean addressedByEvent = "identity.mfa-code-issued".equals(event.eventType());
        if (!addressedByEvent && (recipient == null || recipient.isBlank())) {
            throw new IllegalStateException("bank.notification.events.recipient must be set to consume events");
        }
        return mapper.toRequest(event, recipient)
                .map(request -> {
                    boolean created = notifications.sendAsSystem(request).created();
                    log.debug("Event {} ({}) -> notification {}", event.eventId(), event.eventType(),
                            created ? "queued" : "already queued");
                    return created;
                })
                .orElse(false);
    }

    /** Mails the customer at the address Customer holds; no gateway, unknown customer or no email means nothing is sent. */
    private boolean ingestForCustomer(EventEnvelope event, java.util.UUID customerId) {
        if (contacts == null) {
            log.debug("Event {} ignored: contact lookup is disabled", event.eventId());
            return false;
        }
        String email = contacts.find(customerId).map(c -> c.email()).filter(e -> e != null && !e.isBlank()).orElse(null);
        if (email == null) {
            log.info("Event {} ({}) skipped: customer has no email on file", event.eventId(), event.eventType());
            return false;
        }
        boolean created = notifications.sendAsSystem(mapper.toCustomerRequest(event, email)).created();
        log.debug("Event {} ({}) -> customer notification {}", event.eventId(), event.eventType(),
                created ? "queued" : "already queued");
        return created;
    }
}
