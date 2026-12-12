package com.finance.wealth_service.recurring;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.recurring.actions.RecordAutoOccurrencesAction;
import com.finance.wealth_service.recurring.entity.Recurring;
import com.finance.wealth_service.recurring.entity.RecurringFrequency;
import com.finance.wealth_service.recurring.entity.RecurringMode;
import com.finance.wealth_service.recurring.repository.RecurringRepository;
import com.finance.wealth_service.support.TestUsers;
import com.finance.wealth_service.transaction.entity.Transaction;
import com.finance.wealth_service.transaction.entity.TransactionCategory;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S5. The server records AUTO recurrings itself: every occurrence due up to today, once,
 * oldest first, on its own date. One the ledger refuses stays pending, with the rest of
 * that schedule, and is listed as due with the ledger's reason.
 *
 * <p>Not {@code @Transactional}: the job opens one transaction per occurrence, and a
 * refusal must roll back only its own. So each test commits its data under fresh users
 * and removes it afterwards, and every assertion is scoped to those users, since the job
 * sees every user's AUTO recurrings. A test that checks a run's totals first runs the
 * job until a run claims nothing, so every recurring left due today by earlier tests has
 * used up today's attempts and the totals count only its own.
 */
@SpringBootTest
class AutoOccurrencesTests {
    private static final String NO_MONEY = "Final Value from source bucket can't be less than 0";

    @Autowired RecordAutoOccurrencesAction job;
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired BucketRepository buckets;
    @Autowired RecurringRepository recurrings;
    @Autowired TransactionRepository transactions;
    @Autowired JdbcTemplate jdbc;

    final LocalDate today = LocalDate.now();
    final List<UUID> createdUsers = new ArrayList<>();

    @AfterEach
    void cleanup() {
        for (UUID userId : createdUsers) {
            jdbc.update("DELETE FROM transactions WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM recurring WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM buckets WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM accounts WHERE user_id = ?", userId);
            jdbc.update("DELETE FROM users WHERE id = ?", userId);
        }
    }

    private User user(String name) {
        User user = users.saveAndFlush(TestUsers.newUser(name));
        createdUsers.add(user.getId());
        return user;
    }

    private UUID account(User user, String amount) {
        return accounts.saveAndFlush(new Account(user.getId(), "Main", new BigDecimal(amount))).getId();
    }

    private UUID bucket(User user, UUID accountId, String amount) {
        return buckets.saveAndFlush(new Bucket(user.getId(), accountId, "Car", new BigDecimal(amount))).getId();
    }

    /** A weekly recurring on today's weekday from {@code daysAgo} days ago: due on today-14, today-7 and today for 14. */
    private Recurring weeklySince(User user, int daysAgo, UUID from, UUID fromBucket, UUID to, String amount,
                                  RecurringMode mode) {
        return recurrings.saveAndFlush(new Recurring(user.getId(), "Weekly", from, to, fromBucket, null,
                new BigDecimal(amount), TransactionCategory.OTHER, RecurringFrequency.WEEKLY,
                today.getDayOfWeek().getValue(), today.minusDays(daysAgo), null, mode));
    }

    /** A weekly AUTO income of 10.00 into the account. */
    private Recurring autoIncome(User user, UUID accountId) {
        return weeklySince(user, 14, null, null, accountId, "10.00", RecurringMode.AUTO);
    }

    /** A weekly AUTO expense of 50.00 out of the bucket. */
    private Recurring autoFromBucket(User user, UUID accountId, UUID bucketId) {
        return weeklySince(user, 14, accountId, bucketId, null, "50.00", RecurringMode.AUTO);
    }

    private List<Transaction> movementsOf(User user) {
        return transactions.findByUserId(user.getId()).stream()
                .sorted(Comparator.comparing(Transaction::getOccurredAt))
                .toList();
    }

    private List<LocalDate> datesOf(User user) {
        return movementsOf(user).stream().map(Transaction::getOccurredAt).toList();
    }

    private Recurring reload(Recurring recurring) {
        return recurrings.findById(recurring.getId()).orElseThrow();
    }

    private void tryEverythingDueFromEarlierTests() {
        Stream.generate(() -> job.execute(today))
                .takeWhile(run -> run.recurrings() > 0)
                .reduce(RecordAutoOccurrencesAction.AutoRun.NONE, RecordAutoOccurrencesAction.AutoRun::plus);
    }

    private List<User> ownersWithAnAutoIncome(int count) {
        return IntStream.range(0, count).mapToObj(index -> {
            User owner = user("Auto owner " + index);
            autoIncome(owner, account(owner, "0.00"));
            return owner;
        }).toList();
    }

    private LocalDate autoTriedOn(Recurring recurring) {
        return jdbc.queryForObject("SELECT auto_tried_on FROM recurring WHERE id = ?", LocalDate.class,
                recurring.getId());
    }

    /** How many of these owners' recurrings still carry a lease. */
    private int leasedRecurringsOf(List<User> owners) {
        return owners.stream()
                .mapToInt(owner -> jdbc.queryForObject(
                        "SELECT count(*) FROM recurring WHERE user_id = ? AND auto_claimed_until IS NOT NULL",
                        Integer.class, owner.getId()))
                .sum();
    }

    private void leaseUntil(Recurring recurring, String interval) {
        jdbc.update("UPDATE recurring SET auto_claimed_until = now() + ?::interval WHERE id = ?",
                interval, recurring.getId());
    }

    private RecordAutoOccurrencesAction action(int workers, int attempts, Duration lease, int poolSize) {
        return new RecordAutoOccurrencesAction(null, null, null, null, null, null, null,
                workers, attempts, lease, poolSize);
    }

    private int autoAttempts(Recurring recurring) {
        return jdbc.queryForObject("SELECT auto_attempts FROM recurring WHERE id = ?", Integer.class,
                recurring.getId());
    }

    private MockMvc mvcAs(User user) {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(user))).build();
    }

    // Contract (a): recorded once each, on their own dates

    @Test
    void everyDueOccurrenceIsRecordedOnItsOwnDateOldestFirst() {
        User user = user("Auto income");
        UUID accountId = account(user, "0.00");
        Recurring salary = autoIncome(user, accountId);

        job.execute(today);

        assertThat(datesOf(user)).containsExactly(today.minusDays(14), today.minusDays(7), today);
        assertThat(reload(salary).getNextOn()).isEqualTo(today.plusDays(7));
        assertThat(reload(salary).getPendingReason()).isNull();
        assertThat(accounts.findById(accountId).orElseThrow().getCurrentAmount()).isEqualByComparingTo("30.00");
    }

    @Test
    void aSecondRunRecordsNothing() {
        User user = user("Auto twice");
        UUID accountId = account(user, "0.00");
        Recurring salary = autoIncome(user, accountId);

        job.execute(today);
        Long version = reload(salary).getVersion();
        job.execute(today);
        job.execute(today);

        assertThat(movementsOf(user)).hasSize(3);
        assertThat(reload(salary).getNextOn()).isEqualTo(today.plusDays(7));
        assertThat(reload(salary).getVersion()).isEqualTo(version);
        assertThat(accounts.findById(accountId).orElseThrow().getCurrentAmount()).isEqualByComparingTo("30.00");
    }

    @Test
    void recordedMovementsAreLinkedToTheirOccurrenceAndCarryNoDevice() {
        User user = user("Auto links");
        UUID accountId = account(user, "0.00");
        Recurring salary = autoIncome(user, accountId);

        job.execute(today);

        assertThat(movementsOf(user)).hasSize(3).allSatisfy(movement -> {
            assertThat(movement.getRecurringId()).isEqualTo(salary.getId());
            assertThat(movement.getOccurrenceOn()).isEqualTo(movement.getOccurredAt());
            assertThat(movement.getDeviceId()).isNull();
            assertThat(movement.getDescription()).isEqualTo("Weekly");
            assertThat(movement.getCategory()).isEqualTo(TransactionCategory.OTHER);
            assertThat(movement.getTransactionAmount()).isEqualByComparingTo("10.00");
        });
    }

    @Test
    void anOccurrenceRecordedBeforeIsNotRecordedAgain() {
        User user = user("Auto already recorded");
        UUID accountId = account(user, "0.00");
        Recurring salary = autoIncome(user, accountId);
        // Another run recorded the oldest occurrence but crashed before moving the schedule on.
        job.execute(today.minusDays(14));
        jdbc.update("UPDATE recurring SET next_on = ? WHERE id = ?", today.minusDays(14), salary.getId());

        job.execute(today);

        assertThat(datesOf(user)).containsExactly(today.minusDays(14), today.minusDays(7), today);
        assertThat(reload(salary).getNextOn()).isEqualTo(today.plusDays(7));
        assertThat(accounts.findById(accountId).orElseThrow().getCurrentAmount()).isEqualByComparingTo("30.00");
    }

    // Contract (b): a refused occurrence stays pending with the reason

    @Test
    void aRefusedOccurrenceStaysPendingWithTheRestOfTheSchedule() throws Exception {
        User user = user("Auto refused");
        UUID accountId = account(user, "500.00");
        UUID bucketId = bucket(user, accountId, "100.00");
        Recurring insurance = autoFromBucket(user, accountId, bucketId);

        job.execute(today);

        assertThat(datesOf(user)).containsExactly(today.minusDays(14), today.minusDays(7));
        Recurring held = reload(insurance);
        assertThat(held.getNextOn()).isEqualTo(today);
        assertThat(held.getPendingReason()).isEqualTo(NO_MONEY);
        assertThat(buckets.findById(bucketId).orElseThrow().getCurrentAmount()).isEqualByComparingTo("0.00");

        mvcAs(user).perform(get("/v1/recurring/due"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].recurringId").value(insurance.getId().toString()))
                .andExpect(jsonPath("$[0].dueOn").value(today.toString()))
                .andExpect(jsonPath("$[0].reason").value(NO_MONEY));
    }

    @Test
    void everyPendingOccurrenceOfAHeldRecurringCarriesTheReason() throws Exception {
        User user = user("Auto all held");
        UUID accountId = account(user, "500.00");
        UUID bucketId = bucket(user, accountId, "0.00");
        Recurring insurance = autoFromBucket(user, accountId, bucketId);

        job.execute(today);

        assertThat(movementsOf(user)).isEmpty();
        assertThat(reload(insurance).getNextOn()).isEqualTo(today.minusDays(14));
        mvcAs(user).perform(get("/v1/recurring/due"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].dueOn").value(today.minusDays(14).toString()))
                .andExpect(jsonPath("$[1].dueOn").value(today.minusDays(7).toString()))
                .andExpect(jsonPath("$[2].dueOn").value(today.toString()))
                .andExpect(jsonPath("$[0].reason").value(NO_MONEY))
                .andExpect(jsonPath("$[1].reason").value(NO_MONEY))
                .andExpect(jsonPath("$[2].reason").value(NO_MONEY));
    }

    @Test
    void aHeldRecurringIsNotRewrittenByLaterRuns() {
        User user = user("Auto held twice");
        UUID accountId = account(user, "500.00");
        UUID bucketId = bucket(user, accountId, "100.00");
        Recurring insurance = autoFromBucket(user, accountId, bucketId);

        job.execute(today);
        Long version = reload(insurance).getVersion();
        job.execute(today);

        assertThat(movementsOf(user)).hasSize(2);
        assertThat(reload(insurance).getVersion()).isEqualTo(version);
        assertThat(reload(insurance).getPendingReason()).isEqualTo(NO_MONEY);
    }

    @Test
    void aHeldOccurrenceIsRecordedByTheNextRunTheSameDayOnceTheMoneyIsThere() throws Exception {
        User user = user("Auto recovers");
        UUID accountId = account(user, "500.00");
        UUID bucketId = bucket(user, accountId, "100.00");
        Recurring insurance = autoFromBucket(user, accountId, bucketId);
        job.execute(today);
        assertThat(reload(insurance).getPendingReason()).isEqualTo(NO_MONEY);

        Bucket car = buckets.findById(bucketId).orElseThrow();
        car.setCurrentAmount(new BigDecimal("50.00"));
        buckets.saveAndFlush(car);
        job.execute(today);

        assertThat(datesOf(user)).containsExactly(today.minusDays(14), today.minusDays(7), today);
        Recurring recorded = reload(insurance);
        assertThat(recorded.getNextOn()).isEqualTo(today.plusDays(7));
        assertThat(recorded.getPendingReason()).isNull();
        mvcAs(user).perform(get("/v1/recurring/due"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void oneRecurringRefusingDoesNotStopTheOthers() {
        User refused = user("Auto refuses");
        UUID refusedAccount = account(refused, "500.00");
        UUID emptyBucket = bucket(refused, refusedAccount, "0.00");
        Recurring insurance = autoFromBucket(refused, refusedAccount, emptyBucket);
        Recurring salary = autoIncome(refused, refusedAccount);

        User other = user("Auto other user");
        UUID otherAccount = account(other, "0.00");
        Recurring otherSalary = autoIncome(other, otherAccount);

        job.execute(today);

        assertThat(transactions.findByUserId(refused.getId()))
                .extracting(Transaction::getRecurringId).containsOnly(salary.getId()).hasSize(3);
        assertThat(reload(insurance).getPendingReason()).isEqualTo(NO_MONEY);
        assertThat(reload(salary).getNextOn()).isEqualTo(today.plusDays(7));
        assertThat(datesOf(other)).containsExactly(today.minusDays(14), today.minusDays(7), today);
        assertThat(reload(otherSalary).getNextOn()).isEqualTo(today.plusDays(7));
    }

    @Test
    void aHeldAutoOccurrenceStillCannotBeConfirmedOrSkipped() throws Exception {
        User user = user("Auto held confirm");
        UUID accountId = account(user, "500.00");
        UUID bucketId = bucket(user, accountId, "100.00");
        Recurring insurance = autoFromBucket(user, accountId, bucketId);
        job.execute(today);

        MockMvc mvc = mvcAs(user);
        mvc.perform(post("/v1/recurring/" + insurance.getId() + "/confirm")).andExpect(status().isConflict());
        mvc.perform(post("/v1/recurring/" + insurance.getId() + "/skip")).andExpect(status().isConflict());
    }

    // Contract (c): CONFIRM is left to the user

    @Test
    void confirmRecurringsAreLeftForTheUser() throws Exception {
        User user = user("Confirm untouched");
        UUID accountId = account(user, "0.00");
        Recurring salary = weeklySince(user, 14, null, null, accountId, "10.00", RecurringMode.CONFIRM);

        job.execute(today);

        assertThat(movementsOf(user)).isEmpty();
        assertThat(reload(salary).getNextOn()).isEqualTo(today.minusDays(14));
        mvcAs(user).perform(get("/v1/recurring/due"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(3)))
                .andExpect(jsonPath("$[0].dueOn").value(today.minusDays(14).toString()))
                .andExpect(jsonPath("$[1].dueOn").value(today.minusDays(7).toString()))
                .andExpect(jsonPath("$[2].dueOn").value(today.toString()))
                .andExpect(jsonPath("$[0].reason").value(nullValue()))
                .andExpect(jsonPath("$[2].reason").value(nullValue()));
    }

    @Test
    void anAutoOccurrenceTheJobHasNotSeenYetIsNotListedAsDue() throws Exception {
        User user = user("Auto not run yet");
        UUID accountId = account(user, "0.00");
        autoIncome(user, accountId);

        mvcAs(user).perform(get("/v1/recurring/due"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void anAutoRecurringNotDueYetIsLeftAlone() {
        User user = user("Auto future");
        UUID accountId = account(user, "0.00");
        Recurring salary = recurrings.saveAndFlush(new Recurring(user.getId(), "Later", null, accountId, null, null,
                new BigDecimal("10.00"), TransactionCategory.OTHER, RecurringFrequency.WEEKLY,
                today.getDayOfWeek().getValue(), today.plusDays(1), null, RecurringMode.AUTO));

        job.execute(today);

        assertThat(movementsOf(user)).isEmpty();
        assertThat(reload(salary).getNextOn()).isEqualTo(today.plusDays(7));
    }

    // Workers claim one owner at a time, each owner once a day

    @Test
    void oneRunRecordsEveryOwnersOccurrencesExactlyOnce() {
        tryEverythingDueFromEarlierTests();
        List<User> owners = ownersWithAnAutoIncome(25);

        RecordAutoOccurrencesAction.AutoRun run = job.execute(today);

        assertThat(run).isEqualTo(new RecordAutoOccurrencesAction.AutoRun(25, 75, 0, 0, 0));
        assertThat(owners).allSatisfy(owner ->
                assertThat(datesOf(owner)).containsExactly(today.minusDays(14), today.minusDays(7), today));
        assertThat(leasedRecurringsOf(owners)).isZero();
    }

    @Test
    void anOwnersRecurringsRunOneAfterAnotherOldestDueFirst() {
        tryEverythingDueFromEarlierTests();
        User user = user("Auto one bucket");
        UUID accountId = account(user, "500.00");
        UUID bucketId = bucket(user, accountId, "150.00");
        Recurring later = weeklySince(user, 7, accountId, bucketId, null, "50.00", RecurringMode.AUTO);
        Recurring older = weeklySince(user, 14, accountId, bucketId, null, "50.00", RecurringMode.AUTO);

        RecordAutoOccurrencesAction.AutoRun run = job.execute(today);

        assertThat(run).isEqualTo(new RecordAutoOccurrencesAction.AutoRun(2, 3, 1, 0, 0));
        assertThat(transactions.findByUserId(user.getId()))
                .extracting(Transaction::getRecurringId).containsOnly(older.getId()).hasSize(3);
        assertThat(reload(older).getNextOn()).isEqualTo(today.plusDays(7));
        assertThat(reload(later).getNextOn()).isEqualTo(today.minusDays(7));
        assertThat(reload(later).getPendingReason()).isEqualTo(NO_MONEY);
    }

    @Test
    void twoRunsAtOnceRecordEveryOccurrenceExactlyOnce() throws Exception {
        tryEverythingDueFromEarlierTests();
        List<User> owners = ownersWithAnAutoIncome(25);
        CyclicBarrier start = new CyclicBarrier(2);
        Callable<RecordAutoOccurrencesAction.AutoRun> replica = () -> {
            start.await();
            return job.execute(today);
        };

        List<RecordAutoOccurrencesAction.AutoRun> runs = new ArrayList<>();
        try (ExecutorService replicas = Executors.newFixedThreadPool(2)) {
            for (Future<RecordAutoOccurrencesAction.AutoRun> run : replicas.invokeAll(List.of(replica, replica))) {
                runs.add(run.get());
            }
        }

        assertThat(runs).allSatisfy(run -> {
            assertThat(run.conflicts()).isZero();
            assertThat(run.refused()).isZero();
            assertThat(run.failed()).isZero();
        });
        assertThat(runs.stream().mapToInt(RecordAutoOccurrencesAction.AutoRun::recurrings).sum()).isEqualTo(25);
        assertThat(runs.stream().mapToInt(RecordAutoOccurrencesAction.AutoRun::recorded).sum()).isEqualTo(75);
        assertThat(owners).allSatisfy(owner ->
                assertThat(datesOf(owner)).containsExactly(today.minusDays(14), today.minusDays(7), today));
        assertThat(leasedRecurringsOf(owners)).isZero();
    }

    @Test
    void aHeldRecurringIsTriedOncePerRunByUpToThreeRunsADay() {
        tryEverythingDueFromEarlierTests();
        User user = user("Auto three tries");
        UUID accountId = account(user, "500.00");
        UUID bucketId = bucket(user, accountId, "100.00");
        Recurring insurance = autoFromBucket(user, accountId, bucketId);

        assertThat(job.execute(today)).isEqualTo(new RecordAutoOccurrencesAction.AutoRun(1, 2, 1, 0, 0));
        assertThat(autoAttempts(insurance)).isEqualTo(1);
        assertThat(leasedRecurringsOf(List.of(user))).isZero();
        assertThat(job.execute(today)).isEqualTo(new RecordAutoOccurrencesAction.AutoRun(1, 0, 1, 0, 0));
        assertThat(autoAttempts(insurance)).isEqualTo(2);
        assertThat(job.execute(today)).isEqualTo(new RecordAutoOccurrencesAction.AutoRun(1, 0, 1, 0, 0));
        assertThat(autoAttempts(insurance)).isEqualTo(3);

        assertThat(job.execute(today)).isEqualTo(RecordAutoOccurrencesAction.AutoRun.NONE);
        assertThat(autoAttempts(insurance)).isEqualTo(3);
        assertThat(movementsOf(user)).hasSize(2);
        assertThat(reload(insurance).getNextOn()).isEqualTo(today);
        assertThat(reload(insurance).getPendingReason()).isEqualTo(NO_MONEY);
    }

    @Test
    void theNextDayTheAttemptsStartAgain() {
        User user = user("Auto tries tomorrow");
        UUID accountId = account(user, "500.00");
        UUID bucketId = bucket(user, accountId, "100.00");
        Recurring insurance = autoFromBucket(user, accountId, bucketId);
        job.execute(today);
        job.execute(today);
        job.execute(today);
        assertThat(autoAttempts(insurance)).isEqualTo(3);

        job.execute(today.plusDays(1));

        assertThat(autoTriedOn(insurance)).isEqualTo(today.plusDays(1));
        assertThat(autoAttempts(insurance)).isEqualTo(1);
        assertThat(movementsOf(user)).hasSize(2);
        assertThat(reload(insurance).getPendingReason()).isEqualTo(NO_MONEY);
    }

    @Test
    void aRecurringAddedAfterItsOwnerWasTriedTodayIsRecordedByTheNextRunToday() {
        User user = user("Auto added later");
        UUID accountId = account(user, "0.00");
        Recurring salary = autoIncome(user, accountId);
        job.execute(today);
        Long version = reload(salary).getVersion();

        Recurring bonus = weeklySince(user, 7, null, null, accountId, "5.00", RecurringMode.AUTO);
        job.execute(today);

        assertThat(transactions.findByUserId(user.getId()))
                .filteredOn(movement -> bonus.getId().equals(movement.getRecurringId()))
                .extracting(Transaction::getOccurredAt)
                .containsExactlyInAnyOrder(today.minusDays(7), today);
        assertThat(movementsOf(user)).hasSize(5);
        assertThat(reload(bonus).getNextOn()).isEqualTo(today.plusDays(7));
        assertThat(reload(salary).getVersion()).isEqualTo(version);
        assertThat(accounts.findById(accountId).orElseThrow().getCurrentAmount()).isEqualByComparingTo("40.00");
    }

    @Test
    void theClaimMarksOnlyTheOwnersDueAutoRecurrings() {
        User user = user("Auto claim scope");
        UUID accountId = account(user, "0.00");
        Recurring salary = autoIncome(user, accountId);
        Recurring confirm = weeklySince(user, 14, null, null, accountId, "10.00", RecurringMode.CONFIRM);
        Recurring notDueYet = recurrings.saveAndFlush(new Recurring(user.getId(), "Later", null, accountId, null,
                null, new BigDecimal("10.00"), TransactionCategory.OTHER, RecurringFrequency.WEEKLY,
                today.getDayOfWeek().getValue(), today.plusDays(1), null, RecurringMode.AUTO));

        job.execute(today);

        assertThat(autoTriedOn(salary)).isEqualTo(today);
        assertThat(autoAttempts(salary)).isEqualTo(1);
        assertThat(autoTriedOn(confirm)).isNull();
        assertThat(autoAttempts(confirm)).isZero();
        assertThat(autoTriedOn(notDueYet)).isNull();
        assertThat(autoAttempts(notDueYet)).isZero();
    }

    @Test
    void anOwnerUnderALiveLeaseIsNotClaimed() {
        User user = user("Auto leased");
        UUID accountId = account(user, "0.00");
        Recurring salary = autoIncome(user, accountId);
        leaseUntil(salary, "10 minutes");

        job.execute(today);

        assertThat(movementsOf(user)).isEmpty();
        assertThat(autoAttempts(salary)).isZero();
        assertThat(reload(salary).getNextOn()).isEqualTo(today.minusDays(14));
    }

    @Test
    void anOwnerWhoseLeaseExpiredIsClaimedAgain() {
        User user = user("Auto lease expired");
        UUID accountId = account(user, "0.00");
        Recurring salary = autoIncome(user, accountId);
        leaseUntil(salary, "-1 minute");

        job.execute(today);

        assertThat(datesOf(user)).containsExactly(today.minusDays(14), today.minusDays(7), today);
        assertThat(leasedRecurringsOf(List.of(user))).isZero();
    }

    @Test
    void fewerThanOneWorkerIsRejected() {
        assertThatThrownBy(() -> action(0, 3, Duration.ofMinutes(15), 10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void asManyWorkersAsPooledConnectionsAreRejected() {
        assertThatThrownBy(() -> action(10, 3, Duration.ofMinutes(15), 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RECURRING_AUTO_WORKERS")
                .hasMessageContaining("spring.datasource.hikari.maximum-pool-size");
        assertThat(action(9, 3, Duration.ofMinutes(15), 10)).isNotNull();
    }

    @Test
    void fewerThanOneAttemptIsRejected() {
        assertThatThrownBy(() -> action(4, 0, Duration.ofMinutes(15), 10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aLeaseThatIsNotPositiveIsRejected() {
        assertThatThrownBy(() -> action(4, 3, Duration.ZERO, 10))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> action(4, 3, Duration.ofMinutes(-1), 10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void migrationAddsTheAutoClaimColumns() {
        List<String> columns = jdbc.queryForList("""
                SELECT column_name || ' ' || data_type || ' ' || is_nullable || ' ' || coalesce(column_default, '-')
                FROM information_schema.columns
                WHERE table_name = 'recurring'
                  AND column_name IN ('auto_tried_on', 'auto_attempts', 'auto_run', 'auto_claimed_until')
                ORDER BY column_name""", String.class);
        assertThat(columns).containsExactly(
                "auto_attempts integer NO 0",
                "auto_claimed_until timestamp with time zone YES -",
                "auto_run uuid YES -",
                "auto_tried_on date YES -");
    }

    @Test
    void migrationAddsThePendingReasonColumn() {
        List<String> type = jdbc.queryForList("""
                SELECT data_type FROM information_schema.columns
                WHERE table_name = 'recurring' AND column_name = 'pending_reason'""", String.class);
        assertThat(type).containsExactly("text");
    }
}
