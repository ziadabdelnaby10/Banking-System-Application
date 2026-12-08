package org.bank.notification.delivery;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class RetryPolicyTest {

    private final RetryPolicy policy = new RetryPolicy(Duration.ofSeconds(30), Duration.ofMinutes(10));

    @Test
    void delayDoublesWithEachFailure() {
        assertThat(policy.delayAfter(1)).isEqualTo(Duration.ofSeconds(30));
        assertThat(policy.delayAfter(2)).isEqualTo(Duration.ofSeconds(60));
        assertThat(policy.delayAfter(3)).isEqualTo(Duration.ofSeconds(120));
    }

    @Test
    void delayIsCappedAndNeverOverflows() {
        assertThat(policy.delayAfter(10)).isEqualTo(Duration.ofMinutes(10));
        assertThat(policy.delayAfter(10_000)).isEqualTo(Duration.ofMinutes(10));
        assertThat(policy.delayAfter(0)).isEqualTo(Duration.ofSeconds(30));
    }
}
