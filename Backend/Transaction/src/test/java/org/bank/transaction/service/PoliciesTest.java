package org.bank.transaction.service;

import org.bank.common.dto.enums.TransactionStatus;
import org.bank.common.dto.enums.TransactionType;
import org.bank.common.dto.request.PostJournalBatchRequest;
import org.bank.common.exception.BusinessRuleException;
import org.bank.transaction.config.TransactionProperties;
import org.bank.transaction.model.Transaction;
import org.bank.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PoliciesTest {

    private static final UUID CASH = UUID.fromString("00000000-0000-7000-8000-000000000001");
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-23T10:00:00Z"), ZoneOffset.UTC);

    private final TransactionProperties properties = new TransactionProperties(CASH,
            new TransactionProperties.Limits(new BigDecimal("1000.00"), new BigDecimal("1500.00")),
            new TransactionProperties.Approval(new BigDecimal("500.00")),
            new TransactionProperties.Clients(new TransactionProperties.Client(null, true, null, null),
                    new TransactionProperties.Client(null, true, null, null)));

    @Test
    void approvalIsRequiredFromTheThresholdAndForEveryReversal() {
        ApprovalPolicy policy = new ApprovalPolicy(properties);

        assertThat(policy.requiresApproval(TransactionType.TRANSFER, new BigDecimal("499.99"))).isFalse();
        assertThat(policy.requiresApproval(TransactionType.TRANSFER, new BigDecimal("500.00"))).isTrue();
        assertThat(policy.requiresApproval(TransactionType.REVERSAL, new BigDecimal("1.00"))).isTrue();
    }

    @Test
    void perTransactionLimitIsEnforced() {
        TransactionRepository repository = Mockito.mock(TransactionRepository.class);
        TransactionLimitPolicy policy = new TransactionLimitPolicy(properties, repository, CLOCK);

        assertThatThrownBy(() -> policy.check(TransactionType.DEPOSIT, null, new BigDecimal("1000.01")))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("per-transaction");
        assertThatCode(() -> policy.check(TransactionType.DEPOSIT, null, new BigDecimal("1000.00"))).doesNotThrowAnyException();
        verify(repository, never()).sumDebited(any(), any(), any(), any());
    }

    @Test
    void dailyLimitCountsWhatWasAlreadyDebitedToday() {
        TransactionRepository repository = Mockito.mock(TransactionRepository.class);
        UUID account = UUID.randomUUID();
        OffsetDateTime startOfDay = OffsetDateTime.parse("2026-11-23T00:00:00Z");
        when(repository.sumDebited(eq(account), eq(startOfDay), any(), eq(TransactionType.REVERSAL)))
                .thenReturn(new BigDecimal("900.00"));
        TransactionLimitPolicy policy = new TransactionLimitPolicy(properties, repository, CLOCK);

        assertThatCode(() -> policy.check(TransactionType.WITHDRAWAL, account, new BigDecimal("600.00"))).doesNotThrowAnyException();
        assertThatThrownBy(() -> policy.check(TransactionType.WITHDRAWAL, account, new BigDecimal("600.01")))
                .isInstanceOf(BusinessRuleException.class).hasMessageContaining("daily");
    }

    @Test
    void reversalsAreExemptFromLimits() {
        TransactionRepository repository = Mockito.mock(TransactionRepository.class);
        TransactionLimitPolicy policy = new TransactionLimitPolicy(properties, repository, CLOCK);

        assertThatCode(() -> policy.check(TransactionType.REVERSAL, UUID.randomUUID(), new BigDecimal("99999.00")))
                .doesNotThrowAnyException();
    }

    @Test
    void fingerprintIgnoresAmountScaleAndWhitespaceButNotContent() {
        RequestFingerprint fingerprint = new RequestFingerprint();
        UUID account = UUID.randomUUID();

        String a = fingerprint.of(TransactionType.DEPOSIT, account, new BigDecimal("10.5"), "EGP", " rent ");
        String b = fingerprint.of(TransactionType.DEPOSIT, account, new BigDecimal("10.50"), "EGP", "rent");
        String c = fingerprint.of(TransactionType.DEPOSIT, account, new BigDecimal("10.51"), "EGP", "rent");

        assertThat(a).isEqualTo(b).isNotEqualTo(c).hasSize(64);
    }

    @Test
    void ledgerBatchDebitsTheSourceAndCreditsTheDestinationUsingCashForAMissingSide() {
        LedgerBatchFactory factory = new LedgerBatchFactory(properties);
        UUID customer = UUID.randomUUID();

        Transaction deposit = Transaction.draft("TXN-2026-00000009", TransactionType.DEPOSIT, new BigDecimal("75.00"), "EGP",
                null, customer, "BR001", null, null, "corr", UUID.randomUUID(), OffsetDateTime.now(CLOCK));
        PostJournalBatchRequest batch = factory.forTransaction(deposit);

        assertThat(batch.batchRef()).isEqualTo("TXN-2026-00000009");
        assertThat(batch.entries()).hasSize(2);
        assertThat(batch.entries().get(0).accountId()).isEqualTo(CASH);
        assertThat(batch.entries().get(0).entryType().name()).isEqualTo("DEBIT");
        assertThat(batch.entries().get(1).accountId()).isEqualTo(customer);
        assertThat(batch.entries().get(1).entryType().name()).isEqualTo("CREDIT");
        assertThat(deposit.getStatus()).isEqualTo(TransactionStatus.DRAFT);
    }
}
