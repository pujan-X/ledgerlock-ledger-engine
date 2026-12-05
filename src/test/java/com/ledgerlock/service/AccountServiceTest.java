package com.ledgerlock.service;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.CreateAccountRequest;
import com.ledgerlock.dto.response.AccountResponse;
import com.ledgerlock.dto.response.BalanceResponse;
import com.ledgerlock.exception.InvalidCurrencyException;
import com.ledgerlock.mapper.AccountMapper;
import com.ledgerlock.mapper.TransactionMapper;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.LedgerUserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AccountServiceTest {

    @Mock
    private AccountRepository accountRepository;

    @Mock
    private UserRepository userRepository;

    @Mock
    private LedgerEntryRepository ledgerEntryRepository;

    @Mock
    private AuditService auditService;

    private AccountService accountService;

    @BeforeEach
    void setUp() {
        accountService = new AccountService(
                accountRepository,
                userRepository,
                ledgerEntryRepository,
                auditService,
                new AccountMapper(),
                new TransactionMapper()
        );
    }

    @Test
    void createAccountPersistsAndWritesAuditLog() {
        UUID customerId = UUID.randomUUID();
        LedgerUserPrincipal customer = new LedgerUserPrincipal(
                customerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );
        when(accountRepository.save(any(Account.class))).thenAnswer(inv -> inv.getArgument(0));

        AccountResponse response = accountService.createAccount(
                new CreateAccountRequest("Main USD", AccountType.CUSTOMER_WALLET, "usd", false, null),
                customer
        );

        assertThat(response.ownerId()).isEqualTo(customerId);
        assertThat(response.currency()).isEqualTo("USD");
        verify(auditService).record(
                eq("alice@ledgerlock.dev"),
                eq("ACCOUNT_CREATED"),
                eq("ACCOUNT"),
                eq(response.id().toString()),
                any()
        );
    }

    @Test
    void createAccountRejectsInvalidIsoCurrency() {
        LedgerUserPrincipal customer = new LedgerUserPrincipal(
                UUID.randomUUID(), "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        assertThatThrownBy(() -> accountService.createAccount(
                new CreateAccountRequest("Bad Currency", AccountType.CUSTOMER_WALLET, "ZZZ", false, null),
                customer
        )).isInstanceOf(InvalidCurrencyException.class);
    }

    @Test
    void customerCannotCreateAccountForAnotherOwner() {
        LedgerUserPrincipal customer = new LedgerUserPrincipal(
                UUID.randomUUID(), "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        assertThatThrownBy(() -> accountService.createAccount(
                new CreateAccountRequest("Hijack", AccountType.CUSTOMER_WALLET, "USD", false, UUID.randomUUID()),
                customer
        )).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void customerCannotAccessAnotherUsersAccount() {
        UUID ownerId = UUID.randomUUID();
        UUID otherCustomerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        Account account = new Account(accountId, ownerId, "Owner Wallet", AccountType.CUSTOMER_WALLET, "USD", false);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(account));

        LedgerUserPrincipal otherCustomer = new LedgerUserPrincipal(
                otherCustomerId, "bob@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        assertThatThrownBy(() -> accountService.getAccount(accountId, otherCustomer))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void customerCannotCreateNonWalletAccountTypes() {
        LedgerUserPrincipal customer = new LedgerUserPrincipal(
                UUID.randomUUID(), "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        for (AccountType restricted : new AccountType[]{
                AccountType.ASSET, AccountType.LIABILITY, AccountType.EQUITY, AccountType.REVENUE, AccountType.EXPENSE
        }) {
            assertThatThrownBy(() -> accountService.createAccount(
                    new CreateAccountRequest("System Account", restricted, "USD", false, null),
                    customer
            )).isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void adminCanAccessAnyUsersAccount() {
        UUID ownerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        Account account = new Account(accountId, ownerId, "Owner Wallet", AccountType.CUSTOMER_WALLET, "USD", false);
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(account));

        LedgerUserPrincipal admin = new LedgerUserPrincipal(
                UUID.randomUUID(), "admin@ledgerlock.dev", "", true, Set.of(UserRole.ADMIN)
        );

        AccountResponse response = accountService.getAccount(accountId, admin);
        assertThat(response.id()).isEqualTo(accountId);
        assertThat(response.ownerId()).isEqualTo(ownerId);
    }

    @Test
    void getAccountBalanceSupportsCachedAndComputedModes() {
        UUID ownerId = UUID.randomUUID();
        UUID accountId = UUID.randomUUID();
        Account account = new Account(accountId, ownerId, "Wallet", AccountType.CUSTOMER_WALLET, "USD", false);
        account.applyCredit(new BigDecimal("150.00"));
        when(accountRepository.findById(accountId)).thenReturn(Optional.of(account));
        when(ledgerEntryRepository.computeBalanceByAccountId(accountId)).thenReturn(new BigDecimal("150.00"));

        LedgerUserPrincipal owner = new LedgerUserPrincipal(
                ownerId, "alice@ledgerlock.dev", "", true, Set.of(UserRole.CUSTOMER)
        );

        BalanceResponse cached = accountService.getAccountBalance(accountId, "cached", owner);
        BalanceResponse computed = accountService.getAccountBalance(accountId, "computed", owner);

        assertThat(cached.balance()).isEqualByComparingTo("150.0000");
        assertThat(cached.mode()).isEqualTo("cached");
        assertThat(computed.balance()).isEqualByComparingTo("150.0000");
        assertThat(computed.mode()).isEqualTo("computed");

        assertThatThrownBy(() -> accountService.getAccountBalance(accountId, "invalid", owner))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
