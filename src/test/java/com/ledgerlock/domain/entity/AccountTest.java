package com.ledgerlock.domain.entity;

import com.ledgerlock.domain.enums.AccountStatus;
import com.ledgerlock.domain.enums.AccountType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    @Test
    void newAccountInitializesWithZeroScaleFourAndNormalizedCurrency() {
        Account account = new Account(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "  Primary Wallet  ",
                AccountType.CUSTOMER_WALLET,
                "usd",
                false
        );

        assertThat(account.getName()).isEqualTo("Primary Wallet");
        assertThat(account.getCurrency()).isEqualTo("USD");
        assertThat(account.getCachedBalance()).isEqualByComparingTo("0.0000");
        assertThat(account.getCachedBalance().scale()).isEqualTo(4);
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(account.isAllowOverdraft()).isFalse();
    }

    @Test
    void applyCreditAndDebitMaintainExactDecimalScale() {
        Account account = new Account(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Checking",
                AccountType.CUSTOMER_WALLET,
                "EUR",
                false
        );

        BigDecimal afterCredit = account.applyCredit(new BigDecimal("125.50"));
        assertThat(afterCredit).isEqualByComparingTo("125.5000");
        assertThat(afterCredit.scale()).isEqualTo(4);

        BigDecimal afterDebit = account.applyDebit(new BigDecimal("25.125"));
        assertThat(afterDebit).isEqualByComparingTo("100.3750");
        assertThat(afterDebit.scale()).isEqualTo(4);
    }

    @Test
    void applyDebitRejectsNegativeBalanceWhenOverdraftDisabled() {
        Account account = new Account(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Wallet",
                AccountType.CUSTOMER_WALLET,
                "USD",
                false
        );
        account.applyCredit(new BigDecimal("10.00"));

        assertThatThrownBy(() -> account.applyDebit(new BigDecimal("10.0001")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Insufficient funds");
        assertThat(account.getCachedBalance()).isEqualByComparingTo("10.0000");
    }

    @Test
    void applyDebitPermitsNegativeBalanceWhenOverdraftEnabled() {
        Account clearing = new Account(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Treasury Clearing",
                AccountType.ASSET,
                "USD",
                true
        );

        BigDecimal balance = clearing.applyDebit(new BigDecimal("500.00"));
        assertThat(balance).isEqualByComparingTo("-500.0000");
    }

    @Test
    void normalizePositiveAmountRejectsNonPositiveAndExcessPrecision() {
        assertThatThrownBy(() -> Account.normalizePositiveAmount(BigDecimal.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Account.normalizePositiveAmount(new BigDecimal("-1.00")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Account.normalizePositiveAmount(new BigDecimal("1.12345")))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void constructorRejectsInvalidCurrencyCode() {
        assertThatThrownBy(() -> new Account(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "Bad Currency",
                AccountType.CUSTOMER_WALLET,
                "US",
                false
        )).isInstanceOf(IllegalArgumentException.class);
    }
}
