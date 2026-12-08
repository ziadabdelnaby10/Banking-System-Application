package org.bank.notification.messaging;

import org.bank.common.dto.response.CustomerContactResponse;
import org.bank.notification.client.CustomerContactGateway;
import org.bank.notification.service.NotificationService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Customer-addressed events are skipped, not failed, when there is nobody to mail. */
class NotificationEventIngestorTest {

    private final NotificationService notifications = mock(NotificationService.class);
    private final CustomerContactGateway contacts = mock(CustomerContactGateway.class);
    private final JsonMapper json = JsonMapper.builder().build();

    private String message() {
        UUID customerId = UUID.randomUUID();
        return """
                {"eventId":"%s","eventType":"account.opened","aggregateType":"Account","aggregateId":"%s",
                 "occurredAt":"2026-01-01T10:00:00Z","correlationId":"c","schemaVersion":1,
                 "payload":{"customerId":"%s","accountNo":"A1"}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), customerId);
    }

    @Test
    void aCustomerWithoutAnEmailGetsNothing() {
        when(contacts.find(any())).thenReturn(Optional.of(new CustomerContactResponse(UUID.randomUUID(), "C1", "N", org.bank.common.dto.enums.CustomerStatus.ACTIVE, "B1", null, null)));
        var ingestor = new NotificationEventIngestor(notifications, new EventNotificationMapper(), json, "", Optional.of(contacts));

        assertFalse(ingestor.ingest(message()));
        verifyNoInteractions(notifications);
    }

    @Test
    void withoutAContactGatewayCustomerEventsAreIgnored() {
        var ingestor = new NotificationEventIngestor(notifications, new EventNotificationMapper(), json, "", Optional.empty());

        assertFalse(ingestor.ingest(message()));
        verifyNoInteractions(notifications);
    }
}
