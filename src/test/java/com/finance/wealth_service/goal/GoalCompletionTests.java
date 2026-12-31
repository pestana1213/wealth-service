package com.finance.wealth_service.goal;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.common.DeviceId;
import com.finance.wealth_service.common.Movement;
import com.finance.wealth_service.exception.ConflictException;
import com.finance.wealth_service.goal.entity.Goal;
import com.finance.wealth_service.goal.entity.GoalPhoto;
import com.finance.wealth_service.goal.repository.GoalPhotoRepository;
import com.finance.wealth_service.goal.repository.GoalRepository;
import com.finance.wealth_service.support.TestUsers;
import com.finance.wealth_service.transaction.actions.CreateTransactionAction;
import com.finance.wealth_service.transaction.entity.Transaction;
import com.finance.wealth_service.transaction.entity.TransactionCategory;
import com.finance.wealth_service.transaction.entity.TransactionType;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Commits for real, so a refused completion shows what the database kept. */
@SpringBootTest
class GoalCompletionTests {
    private static final LocalDate TODAY = LocalDate.now();
    private static final LocalDate SPENT_ON = TODAY.minusDays(3);

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired BucketRepository buckets;
    @Autowired GoalRepository goals;
    @Autowired GoalPhotoRepository photos;
    @Autowired TransactionRepository transactions;
    @Autowired JdbcTemplate jdbc;
    @MockitoSpyBean CreateTransactionAction createTransaction;
    MockMvc mvc;
    final List<UUID> userIds = new ArrayList<>();
    UUID userId;
    UUID accountId;
    UUID bucketId;
    UUID goalId;

    @BeforeEach
    void setup() {
        User user = newUser("Completion");
        userId = user.getId();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(user))).build();
        accountId = accounts.saveAndFlush(new Account(userId, "Bank", new BigDecimal("100.00"))).getId();
        bucketId = buckets.saveAndFlush(new Bucket(userId, accountId, "House", new BigDecimal("60.00"))).getId();
        goalId = newGoal(bucketId);
    }

    @AfterEach
    void cleanup() {
        for (UUID id : userIds) {
            jdbc.update("DELETE FROM goals WHERE bucket_id IN (SELECT id FROM buckets WHERE user_id = ?)", id);
            jdbc.update("DELETE FROM transactions WHERE user_id = ?", id);
            jdbc.update("DELETE FROM buckets WHERE user_id = ?", id);
            jdbc.update("DELETE FROM accounts WHERE user_id = ?", id);
            jdbc.update("DELETE FROM users WHERE id = ?", id);
        }
    }

    private User newUser(String name) {
        User user = users.saveAndFlush(TestUsers.newUser(name));
        userIds.add(user.getId());
        return user;
    }

    private UUID newGoal(UUID bucket) {
        return goals.saveAndFlush(new Goal(bucket, new BigDecimal("50.00"), null)).getId();
    }

    private static String spending(UUID id, String amount) {
        return "{\"completedOn\":\"" + SPENT_ON + "\",\"expense\":{\"id\":\"" + id + "\",\"amount\":" + amount
                + ",\"category\":\"HOUSE\"}}";
    }

    private static String withoutExpense(LocalDate on) {
        return "{\"completedOn\":\"" + on + "\"}";
    }

    private ResultActions complete(UUID goal, String body) throws Exception {
        return mvc.perform(post("/goals/" + goal + "/completion").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions reopen(String query) throws Exception {
        return mvc.perform(delete("/goals/" + goalId + "/completion" + query));
    }

    private void archiveBucket() {
        jdbc.update("UPDATE buckets SET archived = true WHERE id = ?", bucketId);
    }

    private Goal goal() {
        return goals.findById(goalId).orElseThrow();
    }

    private void assertMoney(String account, String bucket, int movements) {
        assertThat(accounts.findById(accountId).orElseThrow().getCurrentAmount()).isEqualByComparingTo(account);
        assertThat(buckets.findById(bucketId).orElseThrow().getCurrentAmount()).isEqualByComparingTo(bucket);
        assertThat(transactions.findByUserId(userId)).hasSize(movements);
    }

    private void assertUntouched() {
        assertThat(goal().getCompletedOn()).isNull();
        assertThat(goal().getSpentTransactionId()).isNull();
        assertThat(goal().getVersion()).isZero();
        assertMoney("100.00", "60.00", 0);
    }

    @Test
    void completingRecordsTheExpenseFromTheBucket() throws Exception {
        UUID expenseId = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        mvc.perform(post("/goals/" + goalId + "/completion").header(DeviceId.HEADER, device)
                        .contentType(MediaType.APPLICATION_JSON).content(spending(expenseId, "45.50")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(goalId.toString()))
                .andExpect(jsonPath("$.completedOn").value(SPENT_ON.toString()))
                .andExpect(jsonPath("$.spentTransactionId").value(expenseId.toString()))
                .andExpect(jsonPath("$.version").value(1));
        assertMoney("54.50", "14.50", 1);
        assertThat(goal().getVersion()).isEqualTo(1);
        Transaction expense = transactions.findById(expenseId).orElseThrow();
        assertThat(expense.getType()).isEqualTo(TransactionType.EXPENSE);
        assertThat(expense.getSourceBucketId()).isEqualTo(bucketId);
        assertThat(expense.getProviderAccountId()).isEqualTo(accountId);
        assertThat(expense.getDestinationAccountId()).isNull();
        assertThat(expense.getCategory()).isEqualTo(TransactionCategory.HOUSE);
        assertThat(expense.getOccurredAt()).isEqualTo(SPENT_ON);
        assertThat(expense.getDescription()).isEqualTo("House");
        assertThat(expense.getDeviceId()).isEqualTo(device);
    }

    @Test
    void theExpenseKeepsItsOwnDescriptionAndGetsAnIdWhenNoneIsSent() throws Exception {
        complete(goalId, "{\"completedOn\":\"" + TODAY + "\",\"expense\":{\"amount\":10,\"category\":\"CAR\","
                + "\"description\":\"New tyres\"}}").andExpect(status().isCreated());
        Transaction expense = transactions.findById(goal().getSpentTransactionId()).orElseThrow();
        assertThat(expense.getDescription()).isEqualTo("New tyres");
        assertMoney("90.00", "50.00", 1);
    }

    @Test
    void completingWithoutAnExpenseMovesNoMoney() throws Exception {
        complete(goalId, withoutExpense(SPENT_ON)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.spentTransactionId").value(nullValue()));
        assertThat(goal().getCompletedOn()).isEqualTo(SPENT_ON);
        assertMoney("100.00", "60.00", 0);
    }

    @Test
    void anUnreachedGoalCanBeCompleted() throws Exception {
        jdbc.update("UPDATE goals SET goal_amount = 5000 WHERE id = ?", goalId);
        complete(goalId, spending(UUID.randomUUID(), "60.00")).andExpect(status().isCreated());
        assertMoney("40.00", "0.00", 1);
    }

    @Test
    void repeatingACompletionMovesNoMoney() throws Exception {
        UUID expenseId = UUID.randomUUID();
        complete(goalId, spending(expenseId, "45.50")).andExpect(status().isCreated());
        complete(goalId, spending(expenseId, "45.50")).andExpect(status().isOk())
                .andExpect(jsonPath("$.spentTransactionId").value(expenseId.toString()))
                .andExpect(jsonPath("$.version").value(1));
        assertMoney("54.50", "14.50", 1);
    }

    @Test
    void repeatingACompletionWithoutAnExpenseAnswersOk() throws Exception {
        complete(goalId, withoutExpense(SPENT_ON)).andExpect(status().isCreated());
        complete(goalId, withoutExpense(SPENT_ON)).andExpect(status().isOk());
        assertThat(goal().getVersion()).isEqualTo(1);
    }

    @Test
    void refusesADifferentCompletionOfACompletedGoal() throws Exception {
        UUID expenseId = UUID.randomUUID();
        complete(goalId, spending(expenseId, "45.50")).andExpect(status().isCreated());
        String otherDate = spending(expenseId, "45.50").replace(SPENT_ON.toString(), TODAY.toString());
        String noId = "{\"completedOn\":\"" + SPENT_ON + "\",\"expense\":{\"amount\":45.50,\"category\":\"HOUSE\"}}";
        for (String body : new String[]{spending(UUID.randomUUID(), "45.50"), withoutExpense(SPENT_ON), otherDate, noId}) {
            complete(goalId, body).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.detail").value("Goal is already completed"));
        }
        assertMoney("54.50", "14.50", 1);
    }

    @Test
    void refusesAnExpenseOnAGoalCompletedWithoutOne() throws Exception {
        complete(goalId, withoutExpense(SPENT_ON)).andExpect(status().isCreated());
        complete(goalId, spending(UUID.randomUUID(), "10.00")).andExpect(status().isConflict());
        assertMoney("100.00", "60.00", 0);
    }

    @Test
    void twoCompletionsAtOnceMoveTheMoneyOnce() throws Exception {
        String body = spending(UUID.randomUUID(), "25.00");
        Callable<Integer> attempt = () -> complete(goalId, body).andReturn().getResponse().getStatus();
        try (ExecutorService pool = Executors.newFixedThreadPool(2)) {
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> result : pool.invokeAll(List.of(attempt, attempt))) {
                statuses.add(result.get());
            }
            assertThat(statuses).containsExactlyInAnyOrder(201, 200);
        }
        assertMoney("75.00", "35.00", 1);
    }

    @Test
    void refusesACompletionInAnArchivedBucket() throws Exception {
        archiveBucket();
        complete(goalId, withoutExpense(SPENT_ON)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Bucket is archived"));
        complete(goalId, spending(UUID.randomUUID(), "10.00")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Bucket is archived"));
        assertUntouched();
    }

    @Test
    void refusesAnExpenseIdTheCallerAlreadyUsed() throws Exception {
        UUID used = transactions.saveAndFlush(new Transaction(userId, accountId, null, bucketId, null,
                new BigDecimal("10.00"), TransactionType.EXPENSE, TransactionCategory.HOUSE, SPENT_ON, "House")).getId();
        complete(goalId, spending(used, "10.00")).andExpect(status().isConflict());
        assertThat(goal().getCompletedOn()).isNull();
        assertMoney("100.00", "60.00", 1);
    }

    @Test
    void answersNotFoundForAnExpenseIdOfSomeoneElse() throws Exception {
        UUID otherId = newUser("Other").getId();
        UUID otherAccount = accounts.saveAndFlush(new Account(otherId, "Bank", BigDecimal.ZERO)).getId();
        UUID used = transactions.saveAndFlush(new Transaction(otherId, null, otherAccount, null, null,
                new BigDecimal("10.00"), TransactionType.INCOME, TransactionCategory.OTHER, SPENT_ON, null)).getId();
        complete(goalId, spending(used, "10.00")).andExpect(status().isNotFound());
        assertUntouched();
    }

    @Test
    void anExpenseAboveTheBucketLeavesTheGoalOpen() throws Exception {
        complete(goalId, spending(UUID.randomUUID(), "60.01")).andExpect(status().isBadRequest());
        assertUntouched();
    }

    @Test
    void aFailureAfterTheExpenseRollsItBack() throws Exception {
        doAnswer(invocation -> {
            invocation.callRealMethod();
            throw new ConflictException("Failed after posting");
        }).when(createTransaction).execute(any(Movement.class));
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Failed after posting"));
        assertUntouched();
    }

    @Test
    void refusesInvalidCompletions() throws Exception {
        String expense = "{\"completedOn\":\"" + SPENT_ON + "\",\"expense\":{\"category\":\"HOUSE\",";
        for (String body : new String[]{
                "{}",
                withoutExpense(TODAY.plusDays(1)),
                expense + "\"amount\":0}}",
                expense + "\"amount\":-1}}",
                expense + "\"amount\":1.001}}",
                expense + "\"amount\":null}}",
                "{\"completedOn\":\"" + SPENT_ON + "\",\"expense\":{\"amount\":1}}",
                expense + "\"amount\":1,\"description\":\"" + "x".repeat(256) + "\"}}"}) {
            complete(goalId, body).andExpect(status().isBadRequest());
        }
        assertUntouched();
    }

    @Test
    void anUnknownGoalAnswersNotFound() throws Exception {
        complete(UUID.randomUUID(), withoutExpense(SPENT_ON)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Goal not found"));
        mvc.perform(delete("/goals/" + UUID.randomUUID() + "/completion")).andExpect(status().isNotFound());
    }

    @Test
    void anotherGoalOfTheBucketStaysOpen() throws Exception {
        UUID other = newGoal(bucketId);
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isCreated());
        mvc.perform(get("/dashboard")).andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[0].buckets[0].currentAmount").value(14.50))
                .andExpect(jsonPath("$.accounts[0].buckets[0].goals", hasSize(1)))
                .andExpect(jsonPath("$.accounts[0].buckets[0].goals[0].id").value(other.toString()));
        assertThat(goals.findById(other).orElseThrow().getVersion()).isZero();
    }

    @Test
    void reopeningGivesTheMoneyBackOnTheGivenDate() throws Exception {
        UUID expenseId = UUID.randomUUID();
        UUID device = UUID.randomUUID();
        complete(goalId, spending(expenseId, "45.50")).andExpect(status().isCreated());
        LocalDate on = TODAY.minusDays(1);
        mvc.perform(delete("/goals/" + goalId + "/completion?on=" + on).header(DeviceId.HEADER, device))
                .andExpect(status().isNoContent());
        assertMoney("100.00", "60.00", 2);
        assertThat(goal().getCompletedOn()).isNull();
        assertThat(goal().getSpentTransactionId()).isNull();
        assertThat(goal().getVersion()).isEqualTo(2);
        Transaction reversal = transactions.findByUserId(userId).stream()
                .filter(movement -> expenseId.equals(movement.getReversalOf())).findFirst().orElseThrow();
        assertThat(reversal.getOccurredAt()).isEqualTo(on);
        assertThat(reversal.getDeviceId()).isEqualTo(device);
    }

    @Test
    void reopeningDatesTheReversalTodayByDefault() throws Exception {
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isCreated());
        reopen("").andExpect(status().isNoContent());
        assertThat(transactions.findByUserId(userId)).filteredOn(movement -> movement.getReversalOf() != null)
                .singleElement().extracting(Transaction::getOccurredAt).isEqualTo(TODAY);
    }

    @Test
    void reopeningAnOpenGoalChangesNothing() throws Exception {
        reopen("").andExpect(status().isNoContent());
        assertUntouched();
    }

    @Test
    void reopeningTwiceGivesTheMoneyBackOnce() throws Exception {
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isCreated());
        reopen("").andExpect(status().isNoContent());
        reopen("").andExpect(status().isNoContent());
        assertMoney("100.00", "60.00", 2);
        assertThat(goal().getVersion()).isEqualTo(2);
    }

    @Test
    void reopeningAGoalWithoutAnExpenseMovesNoMoney() throws Exception {
        complete(goalId, withoutExpense(SPENT_ON)).andExpect(status().isCreated());
        reopen("").andExpect(status().isNoContent());
        assertThat(goal().getCompletedOn()).isNull();
        assertMoney("100.00", "60.00", 0);
    }

    @Test
    void anExpenseReversedFromHistoryIsNotReversedAgain() throws Exception {
        UUID expenseId = UUID.randomUUID();
        complete(goalId, spending(expenseId, "45.50")).andExpect(status().isCreated());
        mvc.perform(post("/transactions/" + expenseId + "/reversal")).andExpect(status().isCreated());
        assertThat(goal().getCompletedOn()).isEqualTo(SPENT_ON);
        mvc.perform(get("/goals/completed")).andExpect(jsonPath("$[0].id").value(goalId.toString()))
                .andExpect(jsonPath("$[0].spentAmount").value(nullValue()));
        reopen("").andExpect(status().isNoContent());
        assertThat(goal().getCompletedOn()).isNull();
        assertMoney("100.00", "60.00", 2);
    }

    @Test
    void aReopenedGoalNeedsANewExpenseToBeCompletedAgain() throws Exception {
        UUID first = UUID.randomUUID();
        complete(goalId, spending(first, "45.50")).andExpect(status().isCreated());
        reopen("").andExpect(status().isNoContent());
        complete(goalId, spending(first, "45.50")).andExpect(status().isConflict());
        complete(goalId, spending(UUID.randomUUID(), "20.00")).andExpect(status().isCreated());
        assertMoney("80.00", "40.00", 3);
    }

    @Test
    void refusesToReopenInAnArchivedBucket() throws Exception {
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isCreated());
        archiveBucket();
        reopen("").andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("Bucket is archived"));
        assertThat(goal().getCompletedOn()).isEqualTo(SPENT_ON);
        assertMoney("54.50", "14.50", 1);
    }

    @Test
    void refusesToReopenWhenTheBucketMovedToAnotherAccount() throws Exception {
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isCreated());
        UUID broker = accounts.saveAndFlush(new Account(userId, "Broker", BigDecimal.ZERO)).getId();
        jdbc.update("UPDATE buckets SET account_id = ? WHERE id = ?", broker, bucketId);
        reopen("").andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value(
                "A bucket in this transaction has moved to another account, so it can no longer be reversed"));
        assertThat(goal().getCompletedOn()).isEqualTo(SPENT_ON);
        assertMoney("54.50", "14.50", 1);
    }

    @Test
    void refusesAnInvalidReopenDate() throws Exception {
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isCreated());
        reopen("?on=" + TODAY.plusDays(1)).andExpect(status().isBadRequest());
        reopen("?on=yesterday").andExpect(status().isBadRequest());
        assertThat(goal().getCompletedOn()).isEqualTo(SPENT_ON);
        assertMoney("54.50", "14.50", 1);
    }

    @Test
    void listsCompletedGoalsLatestFirstWithArchivedBuckets() throws Exception {
        UUID carId = buckets.saveAndFlush(new Bucket(userId, accountId, "Car", new BigDecimal("30.00"))).getId();
        UUID latest = newGoal(carId);
        UUID sameDay = newGoal(carId);
        newGoal(carId);
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isCreated());
        complete(latest, withoutExpense(TODAY)).andExpect(status().isCreated());
        complete(sameDay, withoutExpense(SPENT_ON)).andExpect(status().isCreated());
        archiveBucket();
        List<String> tied = List.of(goalId.toString(), sameDay.toString()).stream().sorted().toList();
        String house = "$[?(@.id == '" + goalId + "')]";
        mvc.perform(get("/goals/completed")).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains(latest.toString(), tied.get(0), tied.get(1))))
                .andExpect(jsonPath("$[0].bucketArchived").value(false))
                .andExpect(jsonPath("$[0].spentAmount").value(nullValue()))
                .andExpect(jsonPath("$[0].photos", hasSize(0)))
                .andExpect(jsonPath(house + ".bucketId", contains(bucketId.toString())))
                .andExpect(jsonPath(house + ".bucketName", contains("House")))
                .andExpect(jsonPath(house + ".bucketArchived", contains(true)))
                .andExpect(jsonPath(house + ".goalAmount", contains(50.00)))
                .andExpect(jsonPath(house + ".goalObjective", contains(nullValue())))
                .andExpect(jsonPath(house + ".completedOn", contains(SPENT_ON.toString())))
                .andExpect(jsonPath(house + ".spentAmount", contains(45.50)))
                .andExpect(jsonPath(house + ".version", contains(1)));
    }

    @Test
    void deletingACompletedGoalRemovesItsPhotosAndLeavesTheExpense() throws Exception {
        complete(goalId, spending(UUID.randomUUID(), "45.50")).andExpect(status().isCreated());
        UUID photoId = photos.saveAndFlush(new GoalPhoto(null, goalId, new byte[]{1})).getId();
        mvc.perform(delete("/goals/" + goalId)).andExpect(status().isNoContent());
        assertThat(goals.existsById(goalId)).isFalse();
        assertThat(photos.existsById(photoId)).isFalse();
        assertMoney("54.50", "14.50", 1);
    }
}
