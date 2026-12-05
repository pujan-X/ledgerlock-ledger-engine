package com.ledgerlock.mapper;

import com.ledgerlock.domain.entity.LedgerEntry;
import com.ledgerlock.domain.entity.Transaction;
import com.ledgerlock.dto.response.LedgerEntryResponse;
import com.ledgerlock.dto.response.TransactionResponse;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class TransactionMapper {

    public LedgerEntryResponse toEntryResponse(LedgerEntry entry) {
        return new LedgerEntryResponse(
                entry.getId(),
                entry.getTransactionId(),
                entry.getAccountId(),
                entry.getDirection(),
                entry.getAmount(),
                entry.getBalanceAfter(),
                entry.getCreatedAt()
        );
    }

    public TransactionResponse toResponse(Transaction transaction, List<LedgerEntry> entries) {
        List<LedgerEntryResponse> entryResponses = entries.stream()
                .map(this::toEntryResponse)
                .toList();
        return new TransactionResponse(
                transaction.getId(),
                transaction.getIdempotencyKey(),
                transaction.getType(),
                transaction.getStatus(),
                transaction.getDescription(),
                transaction.getReference(),
                transaction.getReversalOf(),
                transaction.getRequestId(),
                transaction.getCreatedAt(),
                entryResponses
        );
    }
}

