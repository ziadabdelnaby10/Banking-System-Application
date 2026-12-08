package org.bank.transaction.mapper;

import org.bank.common.dto.response.TransactionResponse;
import org.bank.common.dto.response.TransactionStatusHistoryResponse;
import org.bank.common.dto.response.TransactionSummaryResponse;
import org.bank.transaction.model.Transaction;
import org.bank.transaction.model.TransactionStatusHistory;
import org.mapstruct.Mapper;

@Mapper(config = MapStructConfig.class)
public interface TransactionMapper {

    TransactionResponse toResponse(Transaction transaction);

    TransactionSummaryResponse toSummary(Transaction transaction);

    TransactionStatusHistoryResponse toHistory(TransactionStatusHistory history);
}
