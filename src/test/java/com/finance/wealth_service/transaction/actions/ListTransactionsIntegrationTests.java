package com.finance.wealth_service.transaction.actions;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.transaction.dto.MovementAcc;
import com.finance.wealth_service.transaction.dto.TransactionDTO;
import com.finance.wealth_service.transaction.dto.CreateTransactionRequest;
import com.finance.wealth_service.auth.AuthenticatedUser;
import com.finance.wealth_service.support.TestUsers;
import com.finance.wealth_service.transaction.entity.TransactionCategory;
import com.finance.wealth_service.transaction.entity.Transaction;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static com.finance.wealth_service.transaction.dto.MovementSource.ACCOUNT;
import static com.finance.wealth_service.transaction.dto.MovementSource.BUCKET;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ListTransactionsIntegrationTests {
    @Autowired ListTransactions listTransactions;
    @Autowired CreateTransactionAction createTransaction;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired BucketRepository buckets;
    @Autowired TransactionTemplate template;
    @Autowired EntityManager entityManager;
    @Autowired JdbcTemplate jdbc;

    UUID userId;
    AuthenticatedUser caller;
    UUID accountId;
    UUID otherAccountId;
    UUID bucketId;
    UUID otherBucketId;

    @BeforeEach
    void setup() {
        User user = users.saveAndFlush(TestUsers.newUser("History"));
        userId = user.getId();
        caller = TestUsers.identityOf(user);
        accountId = accounts.saveAndFlush(new Account(userId, "Moey", new BigDecimal("1000.00"))).getId();
        otherAccountId = accounts.saveAndFlush(new Account(userId, "XTB", new BigDecimal("1000.00"))).getId();
        bucketId = buckets.saveAndFlush(new Bucket(userId, accountId, "Casa", new BigDecimal("100.00"))).getId();
        otherBucketId = buckets.saveAndFlush(new Bucket(userId, accountId, "Carro", new BigDecimal("100.00"))).getId();
    }

    @AfterEach
    void cleanup() {
        template.executeWithoutResult(status -> {
            entityManager.createQuery("delete from Transaction t where t.userId = :userId")
                    .setParameter("userId", userId).executeUpdate();
            buckets.deleteById(otherBucketId);
            buckets.deleteById(bucketId);
            accounts.deleteById(otherAccountId);
            accounts.deleteById(accountId);
            users.deleteById(userId);
        });
    }

    CreateTransactionRequest request(UUID fromAccount, UUID fromBucket, UUID toAccount, UUID toBucket) {
        return new CreateTransactionRequest(null, fromAccount, fromBucket, toAccount, toBucket,
                new BigDecimal("10.00"), TransactionCategory.OTHER, LocalDate.now(), "History test");
    }

    void setCreatedAt(UUID transactionId, Instant createdAt) {
        jdbc.update("update transactions set created_at = ? where id = ?",
                java.sql.Timestamp.from(createdAt), transactionId);
    }

    @Test
    void namesTheBucketsWhenATransferStaysInsideOneAccount() {
        createTransaction.execute(caller, null, request(null, bucketId, null, otherBucketId));

        List<TransactionDTO> history = listTransactions.listTransactions(caller, 0).content();

        assertThat(history).hasSize(1);
        MovementAcc from = history.getFirst().source();
        MovementAcc to = history.getFirst().destination();
        assertThat(from.name()).isEqualTo("Casa");
        assertThat(from.type()).isEqualTo(BUCKET);
        assertThat(to.name()).isEqualTo("Carro");
        assertThat(to.type()).isEqualTo(BUCKET);
        assertThat(from.id()).isNotEqualTo(to.id());
    }

    @Test
    void namesTheAccountsWhenMoneyMovesBetweenThem() {
        createTransaction.execute(caller, null, request(accountId, null, otherAccountId, null));

        List<TransactionDTO> history = listTransactions.listTransactions(caller, 0).content();

        assertThat(history).hasSize(1);
        assertThat(history.getFirst().source().name()).isEqualTo("Moey");
        assertThat(history.getFirst().source().type()).isEqualTo(ACCOUNT);
        assertThat(history.getFirst().destination().name()).isEqualTo("XTB");
    }

    @Test
    void namesTheBucketAndTheAccountWhenABucketPaysIntoAnotherAccount() {
        createTransaction.execute(caller, null, request(null, bucketId, otherAccountId, null));

        List<TransactionDTO> history = listTransactions.listTransactions(caller, 0).content();

        assertThat(history).hasSize(1);
        assertThat(history.getFirst().source().name()).isEqualTo("Casa");
        assertThat(history.getFirst().source().type()).isEqualTo(BUCKET);
        assertThat(history.getFirst().destination().name()).isEqualTo("XTB");
        assertThat(history.getFirst().destination().type()).isEqualTo(ACCOUNT);
    }

    @Test
    void namesTheAccountAndTheBucketWhenMoneyIsAllocated() {
        createTransaction.execute(caller, null, request(accountId, null, null, otherBucketId));

        List<TransactionDTO> history = listTransactions.listTransactions(caller, 0).content();

        assertThat(history).hasSize(1);
        assertThat(history.getFirst().source().name()).isEqualTo("Moey");
        assertThat(history.getFirst().source().type()).isEqualTo(ACCOUNT);
        assertThat(history.getFirst().destination().name()).isEqualTo("Carro");
        assertThat(history.getFirst().destination().type()).isEqualTo(BUCKET);
    }

    @Test
    void ordersSameDayMovementsNewestInsertedFirst() {
        Transaction older = createTransaction.execute(caller, null, request(accountId, null, null, null)).value();
        Transaction newer = createTransaction.execute(caller, null, request(accountId, null, null, null)).value();
        setCreatedAt(older.getId(), Instant.now().minusSeconds(3600));
        setCreatedAt(newer.getId(), Instant.now());

        List<TransactionDTO> history = listTransactions.listTransactions(caller, 0).content();

        assertThat(history).extracting(TransactionDTO::transactionId)
                .containsExactly(newer.getId(), older.getId());
    }

    @Test
    void ordersByMovementDateBeforeInsertionOrder() {
        Transaction today = createTransaction.execute(caller, null, request(accountId, null, null, null)).value();
        Transaction yesterday = createTransaction.execute(caller, null, new CreateTransactionRequest(null, accountId, null, null, null,
                new BigDecimal("10.00"), TransactionCategory.OTHER, LocalDate.now().minusDays(1), "Yesterday")).value();
        setCreatedAt(yesterday.getId(), Instant.now());

        List<TransactionDTO> history = listTransactions.listTransactions(caller, 0).content();

        assertThat(history).extracting(TransactionDTO::transactionId)
                .containsExactly(today.getId(), yesterday.getId());
    }

    @Test
    void unprovisionedCallerHasNoHistory() {
        createTransaction.execute(caller, null, request(null, null, accountId, null));

        assertThat(listTransactions.listTransactions(TestUsers.stranger(), 0).content()).isEmpty();
    }

    @Test
    void leavesIncomeWithoutSourceNull() {
        createTransaction.execute(caller, null, request(null, null, accountId, null));

        List<TransactionDTO> history = listTransactions.listTransactions(caller, 0).content();

        assertThat(history).hasSize(1);
        assertThat(history.getFirst().source()).isNull();
        assertThat(history.getFirst().destination().name()).isEqualTo("Moey");
    }
}
