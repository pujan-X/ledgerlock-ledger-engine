package com.ledgerlock.concurrency;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.ReconciliationStatus;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.CreateAccountRequest;
import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.request.ReverseTransactionRequest;
import com.ledgerlock.dto.request.TransferRequest;
import com.ledgerlock.dto.request.WithdrawalRequest;
import com.ledgerlock.dto.response.ReconciliationReportResponse;
import com.ledgerlock.dto.response.TransactionResponse;
import com.ledgerlock.exception.CurrencyMismatchException;
import com.ledgerlock.exception.InsufficientFundsException;
import com.ledgerlock.exception.ReversalBalanceViolationException;
import com.ledgerlock.exception.TransactionAlreadyReversedException;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.LedgerUserPrincipal;
import com.ledgerlock.service.AccountService;
import com.ledgerlock.service.LedgerService;
import com.ledgerlock.service.ReconciliationService;
import com.ledgerlock.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Property-style ledger test executing seeded random operation sequences (create, deposit, transfer,
 * withdrawal, reversal) across multiple currencies and verifying full conservation, zero overdraft,
 * cached == computed, debits == credits, and reconciliation invariants after every sequence.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.prop@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminStrongPass123!",
        "ledgerlock.admin.seed.full-name=Property Admin"
})
class LedgerPropertyIT extends AbstractIntegrationTest {

    private static final List<String> CURRENCIES = List.of("USD", "EUR");

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private ReconciliationService reconciliationService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void seededRandomOperationSequencesAlwaysPreserveAllLedgerInvariants() {
        long baseSeed = Long.getLong("ledger.property.seed", 20261206L);
        int sequences = 10;
        int stepsPerSequence = 35;

        for (int seq = 0; seq < sequences; seq++) {
            long seed = baseSeed + seq * 997L;
            if (seq > 0) {
                cleanDatabaseAndRedis();
            }
            try {
                runSeededSequence(seed, stepsPerSequence);
            } catch (Throwable failure) {
                throw new AssertionError("Property invariant violated on seed=" + seed, failure);
            }
        }
    }

    private void runSeededSequence(long seed, int steps) {
        Random rng = new Random(seed);
        LedgerUserPrincipal admin = adminPrincipal();

        List<UUID> customerWallets = new ArrayList<>();
        Map<UUID, String> walletCurrency = new LinkedHashMap<>();
        Map<String, BigDecimal> expectedNetFlowByCurrency = new LinkedHashMap<>();
        for (String ccy : CURRENCIES) {
            expectedNetFlowByCurrency.put(ccy, BigDecimal.ZERO.setScale(4));
        }
        List<PostedOp> postedOps = new ArrayList<>();

        // Always start with 4 customer wallets (2 USD, 2 EUR)
        for (int i = 0; i < 4; i++) {
            String currency = CURRENCIES.get(i % CURRENCIES.size());
            UUID id = accountService.createAccount(
                    new CreateAccountRequest("Prop-" + i, AccountType.CUSTOMER_WALLET, currency, false, admin.getUserId()),
                    admin
            ).id();
            customerWallets.add(id);
            walletCurrency.put(id, currency);
        }

        for (int step = 0; step < steps; step++) {
            int op = rng.nextInt(100);
            BigDecimal amount = BigDecimal.valueOf(rng.nextInt(1, 50_000), 2).setScale(4);
            String idemKey = "prop-" + seed + "-" + step;

            if (op < 10 && customerWallets.size() < 10) {
                // Create an extra wallet
                String currency = CURRENCIES.get(rng.nextInt(CURRENCIES.size()));
                UUID id = accountService.createAccount(
                        new CreateAccountRequest("Prop-Dyn-" + step, AccountType.CUSTOMER_WALLET, currency, false, admin.getUserId()),
                        admin
                ).id();
                customerWallets.add(id);
                walletCurrency.put(id, currency);
            } else if (op < 40) {
                // Deposit
                UUID target = customerWallets.get(rng.nextInt(customerWallets.size()));
                String currency = walletCurrency.get(target);
                TransactionResponse tx = ledgerService.deposit(
                        new DepositRequest(target, amount, "Prop deposit", "PD-" + step),
                        idemKey,
                        admin
                );
                expectedNetFlowByCurrency.merge(currency, amount, BigDecimal::add);
                postedOps.add(new PostedOp(tx.id(), currency, amount));
            } else if (op < 65) {
                // Withdrawal
                UUID source = customerWallets.get(rng.nextInt(customerWallets.size()));
                String currency = walletCurrency.get(source);
                try {
                    TransactionResponse tx = ledgerService.withdrawal(
                            new WithdrawalRequest(source, amount, "Prop withdraw", "PW-" + step),
                            idemKey,
                            admin
                    );
                    expectedNetFlowByCurrency.merge(currency, amount.negate(), BigDecimal::add);
                    postedOps.add(new PostedOp(tx.id(), currency, amount.negate()));
                } catch (InsufficientFundsException expected) {
                    // Valid domain rejection
                }
            } else if (op < 90) {
                // Transfer (including occasional cross-currency attempt)
                UUID from = customerWallets.get(rng.nextInt(customerWallets.size()));
                UUID to = customerWallets.get(rng.nextInt(customerWallets.size()));
                if (!from.equals(to)) {
                    try {
                        TransactionResponse tx = ledgerService.transfer(
                                new TransferRequest(from, to, amount, "Prop transfer", "PT-" + step),
                                idemKey,
                                admin
                        );
                        postedOps.add(new PostedOp(tx.id(), walletCurrency.get(from), BigDecimal.ZERO));
                    } catch (InsufficientFundsException | CurrencyMismatchException expected) {
                        // Valid domain rejection
                    }
                }
            } else if (!postedOps.isEmpty()) {
                // Reversal of a previously posted transaction
                PostedOp targetOp = postedOps.get(rng.nextInt(postedOps.size()));
                try {
                    ledgerService.reverseTransaction(
                            targetOp.txId(),
                            new ReverseTransactionRequest("Prop reversal step " + step),
                            idemKey,
                            admin
                    );
                    expectedNetFlowByCurrency.merge(targetOp.currency(), targetOp.externalDelta().negate(), BigDecimal::add);
                } catch (TransactionAlreadyReversedException | ReversalBalanceViolationException expected) {
                    // Valid domain rejection when already reversed or destination spent
                }
            }
        }

        assertSequenceInvariants(seed, expectedNetFlowByCurrency);
    }

    private void assertSequenceInvariants(long seed, Map<String, BigDecimal> expectedNetFlowByCurrency) {
        List<Account> allAccounts = accountRepository.findAll();
        Map<String, BigDecimal> actualCustomerSum = new LinkedHashMap<>();
        Map<String, BigDecimal> actualSettlementSum = new LinkedHashMap<>();
        for (String ccy : CURRENCIES) {
            actualCustomerSum.put(ccy, BigDecimal.ZERO);
            actualSettlementSum.put(ccy, BigDecimal.ZERO);
        }

        for (Account account : allAccounts) {
            BigDecimal computed = ledgerEntryRepository.computeBalanceByAccountId(account.getId());
            assertThat(account.getCachedBalance())
                    .as("cached == computed for account %s on seed %d", account.getId(), seed)
                    .isEqualByComparingTo(computed);

            if (!account.isAllowOverdraft()) {
                assertThat(account.getCachedBalance())
                        .as("non-overdraft account %s must never be negative on seed %d", account.getId(), seed)
                        .isGreaterThanOrEqualTo(BigDecimal.ZERO);
            }

            if (account.getType() == AccountType.CUSTOMER_WALLET) {
                actualCustomerSum.merge(account.getCurrency(), account.getCachedBalance(), BigDecimal::add);
            } else {
                actualSettlementSum.merge(account.getCurrency(), account.getCachedBalance(), BigDecimal::add);
            }
        }

        for (String ccy : CURRENCIES) {
            BigDecimal expected = expectedNetFlowByCurrency.get(ccy);
            assertThat(actualCustomerSum.get(ccy))
                    .as("wallet conservation failed for %s on seed %d", ccy, seed)
                    .isEqualByComparingTo(expected);
            assertThat(actualSettlementSum.get(ccy).add(actualCustomerSum.get(ccy)))
                    .as("zero-sum conservation across settlement + wallets failed for %s on seed %d", ccy, seed)
                    .isEqualByComparingTo(BigDecimal.ZERO);
        }

        BigDecimal netGlobal = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(CASE WHEN direction = 'DEBIT' THEN amount ELSE -amount END), 0) FROM ledger_entries",
                BigDecimal.class
        );
        assertThat(netGlobal)
                .as("global debits == credits failed on seed %d", seed)
                .isEqualByComparingTo(BigDecimal.ZERO);

        ReconciliationReportResponse recon = reconciliationService.runReconciliation("property-test");
        assertThat(recon.status()).isEqualTo(ReconciliationStatus.OK);
        assertThat(recon.mismatchedAccounts()).isZero();
        assertThat(recon.unbalancedTransactions()).isZero();
        assertThat(recon.globalBalanced()).isTrue();
    }

    private LedgerUserPrincipal adminPrincipal() {
        User admin = userRepository.findByEmailIgnoreCase("admin.prop@ledgerlock.dev").orElseThrow();
        return new LedgerUserPrincipal(admin.getId(), admin.getEmail(), "", true, Set.of(UserRole.ADMIN));
    }

    private record PostedOp(UUID txId, String currency, BigDecimal externalDelta) {
    }
}
