package com.ledgerlock.domain.entity;

import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.TransactionStatus;
import com.ledgerlock.domain.enums.TransactionType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LedgerEntryAndTransactionTest {

    @Test
    void ledgerEntryNormalizesAmountAndBalanceAfterScale() {
        UUID txId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();

        LedgerEntry entry = LedgerEntry.of(
                txId,
                accountId,
                EntryDirection.CREDIT,
                new BigDecimal("42.5"),
                new BigDecimal("142.50")
        );

        assertThat(entry.getTransactionId()).isEqualTo(txId);
        assertThat(entry.getAccountId()).isEqualTo(accountId);
        assertThat(entry.getDirection()).isEqualTo(EntryDirection.CREDIT);
        assertThat(entry.getAmount()).isEqualByComparingTo("42.5000");
        assertThat(entry.getAmount().scale()).isEqualTo(4);
        assertThat(entry.getBalanceAfter()).isEqualByComparingTo("142.5000");
        assertThat(entry.getBalanceAfter().scale()).isEqualTo(4);
    }

    @Test
    void ledgerEntryRejectsZeroOrNegativeAmount() {
        assertThatThrownBy(() -> LedgerEntry.of(
                UUID.randomUUID(),
                UUID.randomUUID(),
                EntryDirection.DEBIT,
                BigDecimal.ZERO,
                BigDecimal.ZERO
        )).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void transactionMarkReversedTransitionsOnlyFromPosted() {
        Transaction tx = new Transaction(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "idem-1",
                "hash-1",
                TransactionType.TRANSFER,
                TransactionStatus.POSTED,
                "Test transfer",
                "REF-1",
                null,
                "req-1"
        );

        tx.markReversed();
        assertThat(tx.getStatus()).isEqualTo(TransactionStatus.REVERSED);

        assertThatThrownBy(tx::markReversed)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("POSTED");
    }
}
