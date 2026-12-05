package com.ledgerlock.service;

import com.ledgerlock.domain.entity.Account;
import com.ledgerlock.domain.entity.User;
import com.ledgerlock.domain.enums.AccountType;
import com.ledgerlock.domain.enums.EntryDirection;
import com.ledgerlock.domain.enums.UserRole;
import com.ledgerlock.dto.request.CreateAccountRequest;
import com.ledgerlock.dto.request.DepositRequest;
import com.ledgerlock.dto.request.TransferRequest;
import com.ledgerlock.repository.AccountRepository;
import com.ledgerlock.repository.LedgerEntryRepository;
import com.ledgerlock.repository.UserRepository;
import com.ledgerlock.security.LedgerUserPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "ledgerlock.admin.seed.email=admin.smoke@ledgerlock.dev",
        "ledgerlock.admin.seed.password=AdminSecret123!",
        "ledgerlock.admin.seed.full-name=Smoke Admin",
        "spring.datasource.hikari.connection-timeout=15000"
})
class LedgerConcurrencySmokeTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AccountService accountService;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private LedgerEntryRepository ledgerEntryRepository;

    @Test
    void fiftyThreadsRandomTransfersConserveMoneyWithZeroDeadlocks() throws Exception {
        User admin = userRepository.findByEmailIgnoreCase("admin.smoke@ledgerlock.dev").orElseThrow();
        LedgerUserPrincipal adminPrincipal = new LedgerUserPrincipal(
                admin.getId(), admin.getEmail(), "", true, Set.of(UserRole.ADMIN)
        );

        int accountCount = 4;
        BigDecimal initialPerAccount = new BigDecimal("10000.0000");
        List<UUID> accountIds = new ArrayList<>();
        for (int i = 0; i < accountCount; i++) {
            UUID accountId = accountService.createAccount(
                    new CreateAccountRequest("Wallet-" + i, AccountType.CUSTOMER_WALLET, "USD", false, admin.getId()),
                    adminPrincipal
            ).id();
            ledgerService.deposit(
                    new DepositRequest(accountId, initialPerAccount, "Seed", "SEED-" + i),
                    "smoke-seed-" + i,
                    adminPrincipal
            );
            accountIds.add(accountId);
        }

        int threadCount = 50;
        int transfersPerThread = 5;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int t = 0; t < threadCount; t++) {
            final int threadIndex = t;
            futures.add(executor.submit(() -> {
                readyLatch.countDown();
                startLatch.await();
                ThreadLocalRandom random = ThreadLocalRandom.current();
                for (int op = 0; op < transfersPerThread; op++) {
                    int fromIdx = random.nextInt(accountCount);
                    int toIdx = (fromIdx + 1 + random.nextInt(accountCount - 1)) % accountCount;
                    BigDecimal amount = BigDecimal.valueOf(random.nextInt(1, 20));
                    ledgerService.transfer(
                            new TransferRequest(
                                    accountIds.get(fromIdx),
                                    accountIds.get(toIdx),
                                    amount,
                                    "Concurrent transfer",
                                    "T-" + threadIndex + "-" + op
                            ),
                            "smoke-tx-" + threadIndex + "-" + op,
                            adminPrincipal
                    );
                }
                return null;
            }));
        }

        readyLatch.await();
        startLatch.countDown();

        for (Future<?> future : futures) {
            future.get(); // Fails immediately if any deadlock or exception occurred
        }
        executor.shutdown();

        BigDecimal expectedTotal = initialPerAccount.multiply(BigDecimal.valueOf(accountCount));
        BigDecimal actualTotal = BigDecimal.ZERO;

        for (UUID accountId : accountIds) {
            Account account = accountRepository.findById(accountId).orElseThrow();
            BigDecimal computed = ledgerEntryRepository.computeBalanceByAccountId(accountId);
            assertThat(account.getCachedBalance()).isEqualByComparingTo(computed);
            actualTotal = actualTotal.add(account.getCachedBalance());
        }

        assertThat(actualTotal).isEqualByComparingTo(expectedTotal);

        BigDecimal totalDebits = ledgerEntryRepository.sumAmountByDirection(EntryDirection.DEBIT);
        BigDecimal totalCredits = ledgerEntryRepository.sumAmountByDirection(EntryDirection.CREDIT);
        assertThat(totalDebits).isEqualByComparingTo(totalCredits);
    }
}

