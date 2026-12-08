package org.bank.notification.service;

import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.exception.BusinessRuleException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecipientPolicyAndMaskerTest {

    private final RecipientPolicy policy = new RecipientPolicy();
    private final RecipientMasker masker = new RecipientMasker();

    @Test
    void emailIsTrimmedAndLowerCased() {
        assertThat(policy.normalise(NotificationChannel.EMAIL, "  Jane.Doe@Example.COM ")).isEqualTo("jane.doe@example.com");
    }

    @Test
    void invalidEmailsAreRejected() {
        for (String bad : new String[]{"", "no-at-sign", "a@b", "a b@example.com", "a@example.com\r\nBcc: x@y.com", "<a@b.com>"}) {
            assertThatThrownBy(() -> policy.normalise(NotificationChannel.EMAIL, bad))
                    .as(bad).isInstanceOf(BusinessRuleException.class);
        }
    }

    @Test
    void maskingKeepsFirstCharacterAndDomain() {
        assertThat(masker.mask("jane.doe@example.com")).isEqualTo("j***@example.com");
        assertThat(masker.mask("+201001234567")).isEqualTo("+***");
        assertThat(masker.mask(null)).isNull();
    }
}
