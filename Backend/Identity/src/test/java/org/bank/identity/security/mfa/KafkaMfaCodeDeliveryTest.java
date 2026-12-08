package org.bank.identity.security.mfa;

import org.bank.identity.model.User;
import org.bank.identity.service.OutboxRecorder;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class KafkaMfaCodeDeliveryTest {

    @Test
    void writesAnMfaOutboxEventForTheUsersEmail() {
        OutboxRecorder outbox = mock(OutboxRecorder.class);
        User user = new User();
        user.setEmail("manager1@bank.test");
        UUID userId = UUID.randomUUID();
        org.springframework.test.util.ReflectionTestUtils.setField(user, "id", userId);

        new KafkaMfaCodeDelivery(outbox).deliver(user, "123456", OffsetDateTime.now().plusMinutes(5));

        ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
        verify(outbox).record(eq("MFA"), eq(userId), eq("identity.mfa-code-issued"), payload.capture());
        KafkaMfaCodeDelivery.MfaCodeIssued event = (KafkaMfaCodeDelivery.MfaCodeIssued) payload.getValue();
        assertEquals("manager1@bank.test", event.email());
        assertEquals("123456", event.code());
        assertEquals(5, event.minutes());
        assertFalse(event.toString().contains("123456"), "the code must not reach logs through toString");
    }
}
