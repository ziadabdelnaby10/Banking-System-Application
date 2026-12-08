package org.bank.transaction.service;

import org.bank.common.dto.dto.TransactionOutcome;
import org.bank.common.dto.request.CashDepositRequest;
import org.bank.common.dto.request.CashWithdrawalRequest;
import org.bank.common.dto.request.InternalTransferRequest;
import org.bank.common.dto.request.TransactionDecisionRequest;
import org.bank.common.dto.response.PageResponse;
import org.bank.common.dto.response.TransactionResponse;
import org.bank.common.dto.response.TransactionStatusHistoryResponse;
import org.bank.common.dto.response.TransactionSummaryResponse;
import org.bank.transaction.repository.TransactionSearchCriteria;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.UUID;

public interface TransactionService {

    TransactionOutcome transfer(String idempotencyKey, InternalTransferRequest request);

    TransactionOutcome deposit(String idempotencyKey, CashDepositRequest request);

    TransactionOutcome withdraw(String idempotencyKey, CashWithdrawalRequest request);

    TransactionOutcome reverse(String idempotencyKey, UUID transactionId, TransactionDecisionRequest request);

    TransactionResponse approve(UUID transactionId, TransactionDecisionRequest request);

    TransactionResponse reject(UUID transactionId, TransactionDecisionRequest request);

    TransactionResponse retry(UUID transactionId);

    TransactionResponse get(UUID transactionId);

    PageResponse<TransactionSummaryResponse> search(TransactionSearchCriteria criteria, Pageable pageable);

    List<TransactionStatusHistoryResponse> history(UUID transactionId);
}
