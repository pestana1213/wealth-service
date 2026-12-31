package com.finance.wealth_service.snapshot;

import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.observability.WealthMetrics;
import com.finance.wealth_service.support.TestUsers;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.util.Base64;
import java.util.UUID;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.notNullValue;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class SnapshotTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired ObjectMapper mapper;
    @Autowired MeterRegistry registry;
    /** The three bytes every JPEG starts with, and one more. */
    static final String JPEG = Base64.getEncoder().encodeToString(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, 0});
    MockMvc mvc;
    User me;
    final LocalDate today = LocalDate.now();

    @BeforeEach
    void setup() {
        me = users.saveAndFlush(TestUsers.newUser("Snapshot"));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private MockHttpServletRequestBuilder as(User user, MockHttpServletRequestBuilder request) {
        return request.with(signedInAs(user));
    }

    private UUID create(User user, String path, String json) throws Exception {
        MvcResult result = mvc.perform(as(user, post(path).contentType(MediaType.APPLICATION_JSON).content(json)))
                .andExpect(status().isCreated()).andReturn();
        return UUID.fromString(mapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID account(User user, String name, String amount) throws Exception {
        return create(user, "/accounts",
                "{\"name\":\"" + name + "\",\"type\":\"INVESTMENT\",\"currentAmount\":\"" + amount + "\"}");
    }

    private UUID bucket(User user, UUID account, String name) throws Exception {
        return create(user, "/buckets",
                "{\"accountId\":\"" + account + "\",\"name\":\"" + name + "\",\"currentAmount\":\"0.00\"}");
    }

    private MockHttpServletRequestBuilder income(UUID account, String amount) {
        return post("/transactions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"toAccountId\":\"" + account + "\",\"transactionAmount\":\"" + amount + "\","
                        + "\"category\":\"OTHER\",\"occurredAt\":\"" + today + "\"}");
    }

    private UUID goal(User user, UUID bucket, String amount) throws Exception {
        return create(user, "/goals", "{\"bucketId\":\"" + bucket + "\",\"goalAmount\":\"" + amount + "\"}");
    }

    private void complete(User user, UUID goal, String body) throws Exception {
        mvc.perform(as(user, post("/goals/" + goal + "/completion").contentType(MediaType.APPLICATION_JSON)
                .content(body))).andExpect(status().isCreated());
    }

    private UUID photo(User user, UUID goal) throws Exception {
        return create(user, "/goals/" + goal + "/photos", "{\"data\":\"" + JPEG + "\"}");
    }

    /** A weekly CONFIRM recurring that started a week ago, with that first occurrence skipped. */
    private UUID weeklyWithASkip(User user, UUID account) throws Exception {
        LocalDate weekAgo = today.minusDays(7);
        UUID recurring = create(user, "/v1/recurring",
                "{\"name\":\"Salary\",\"toAccountId\":\"" + account + "\",\"transactionAmount\":\"10.00\","
                        + "\"category\":\"OTHER\",\"frequency\":\"WEEKLY\","
                        + "\"day\":" + weekAgo.getDayOfWeek().getValue() + ",\"startsOn\":\"" + weekAgo + "\","
                        + "\"mode\":\"CONFIRM\"}");
        mvc.perform(as(user, post("/v1/recurring/" + recurring + "/skip"))).andExpect(status().isNoContent());
        return recurring;
    }

    @Test
    void returnsEveryRecordOfTheUserWithVersionsAndAmountsAsText() throws Exception {
        UUID broker = account(me, "Broker", "1000.00");
        UUID car = bucket(me, broker, "Car");
        UUID old = bucket(me, broker, "Old");
        mvc.perform(as(me, delete("/buckets/" + old))).andExpect(status().isNoContent());
        UUID goal = create(me, "/goals", "{\"bucketId\":\"" + car + "\",\"goalAmount\":\"500.00\"}");
        mvc.perform(as(me, income(broker, "100.00"))).andExpect(status().isCreated());
        UUID valuation = create(me, "/accounts/" + broker + "/valuations",
                "{\"value\":\"1200.00\",\"valuedAt\":\"" + today + "\"}");
        UUID recurring = weeklyWithASkip(me, broker);

        mvc.perform(as(me, get("/v1/snapshot")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[*].id", contains(broker.toString())))
                .andExpect(jsonPath("$.accounts[0].currentAmount").value("1100.00"))
                .andExpect(jsonPath("$.accounts[0].version", notNullValue()))
                .andExpect(jsonPath("$.buckets[*].id", containsInAnyOrder(car.toString(), old.toString())))
                .andExpect(jsonPath("$.buckets[?(@.name == 'Old')].archived", contains(true)))
                .andExpect(jsonPath("$.buckets[?(@.name == 'Car')].currentAmount", contains("0.00")))
                .andExpect(jsonPath("$.goals[*].id", contains(goal.toString())))
                .andExpect(jsonPath("$.goals[0].goalAmount").value("500.00"))
                .andExpect(jsonPath("$.transactions", hasSize(1)))
                .andExpect(jsonPath("$.transactions[0].toAccountId").value(broker.toString()))
                .andExpect(jsonPath("$.transactions[0].transactionAmount").value("100.00"))
                .andExpect(jsonPath("$.transactions[0].occurredAt").value(today.toString()))
                .andExpect(jsonPath("$.valuations[*].id", contains(valuation.toString())))
                .andExpect(jsonPath("$.valuations[0].value").value("1200.00"))
                .andExpect(jsonPath("$.recurring[*].id", contains(recurring.toString())))
                .andExpect(jsonPath("$.recurring[0].transactionAmount").value("10.00"))
                .andExpect(jsonPath("$.recurring[0].version", notNullValue()))
                .andExpect(jsonPath("$.skips[0].recurringId").value(recurring.toString()))
                .andExpect(jsonPath("$.skips[0].occurrenceOn").value(today.minusDays(7).toString()));
    }

    @Test
    void keepsCompletedGoalsWithTheirExpenseAndPhotosEvenInAnArchivedBucket() throws Exception {
        UUID bank = account(me, "Bank", "500.00");
        UUID trip = create(me, "/buckets",
                "{\"accountId\":\"" + bank + "\",\"name\":\"Trip\",\"currentAmount\":\"200.00\"}");
        UUID car = bucket(me, bank, "Car");
        UUID spent = goal(me, trip, "200.00");
        UUID spentBefore = goal(me, car, "80.00");
        UUID open = goal(me, car, "90.00");
        UUID expense = UUID.randomUUID();
        complete(me, spent, "{\"completedOn\":\"" + today + "\",\"expense\":{\"id\":\"" + expense
                + "\",\"amount\":\"200.00\",\"category\":\"OTHER\"}}");
        complete(me, spentBefore, "{\"completedOn\":\"" + today.minusDays(1) + "\"}");
        UUID first = photo(me, spent);
        UUID second = photo(me, spent);
        mvc.perform(as(me, delete("/buckets/" + trip))).andExpect(status().isNoContent());

        MvcResult result = mvc.perform(as(me, get("/v1/snapshot")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.buckets[?(@.name == 'Trip')].archived", contains(true)))
                .andExpect(jsonPath("$.goals", hasSize(3)))
                .andExpect(jsonPath("$.goals[?(@.id == '" + spent + "')].completedOn", contains(today.toString())))
                .andExpect(jsonPath("$.goals[?(@.id == '" + spent + "')].spentTransactionId",
                        contains(expense.toString())))
                .andExpect(jsonPath("$.goals[?(@.id == '" + spentBefore + "')].completedOn",
                        contains(today.minusDays(1).toString())))
                .andExpect(jsonPath("$.goals[?(@.id == '" + spentBefore + "')].spentTransactionId",
                        contains(nullValue())))
                .andExpect(jsonPath("$.goals[?(@.id == '" + open + "')].completedOn", contains(nullValue())))
                .andExpect(jsonPath("$.goals[?(@.id == '" + open + "')].spentTransactionId", contains(nullValue())))
                .andExpect(jsonPath("$.goalPhotos[*].id", containsInAnyOrder(first.toString(), second.toString())))
                .andExpect(jsonPath("$.goalPhotos[*].goalId", contains(spent.toString(), spent.toString())))
                .andExpect(jsonPath("$.goalPhotos[0].createdAt", notNullValue()))
                .andReturn();

        assertThat(result.getResponse().getContentAsString()).doesNotContain("\"data\"").doesNotContain(JPEG);
    }

    @Test
    void leavesOutEverythingOfOtherUsers() throws Exception {
        User other = users.saveAndFlush(TestUsers.newUser("Other"));
        UUID theirs = account(other, "Theirs", "50.00");
        UUID theirBucket = bucket(other, theirs, "Trip");
        photo(other, goal(other, theirBucket, "10.00"));
        mvc.perform(as(other, income(theirs, "5.00"))).andExpect(status().isCreated());
        create(other, "/accounts/" + theirs + "/valuations", "{\"value\":\"60.00\",\"valuedAt\":\"" + today + "\"}");
        weeklyWithASkip(other, theirs);
        UUID mine = account(me, "Mine", "0.00");

        mvc.perform(as(me, get("/v1/snapshot")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[*].id", contains(mine.toString())))
                .andExpect(jsonPath("$.buckets", hasSize(0)))
                .andExpect(jsonPath("$.goals", hasSize(0)))
                .andExpect(jsonPath("$.goalPhotos", hasSize(0)))
                .andExpect(jsonPath("$.transactions", hasSize(0)))
                .andExpect(jsonPath("$.valuations", hasSize(0)))
                .andExpect(jsonPath("$.recurring", hasSize(0)))
                .andExpect(jsonPath("$.skips", hasSize(0)));
    }

    @Test
    void saysWhichDeviceRecordedEachMovementAndNullWhenNoneWasNamed() throws Exception {
        String phone = UUID.randomUUID().toString();
        UUID bank = account(me, "Bank", "0.00");
        mvc.perform(as(me, income(bank, "1.00")).header("X-Device-Id", phone)).andExpect(status().isCreated());
        mvc.perform(as(me, income(bank, "2.00"))).andExpect(status().isCreated());

        mvc.perform(as(me, get("/v1/snapshot")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactions[?(@.transactionAmount == '1.00')].deviceId", contains(phone)))
                .andExpect(jsonPath("$.transactions[?(@.transactionAmount == '2.00')].deviceId", contains(nullValue())));
    }

    @Test
    void aUserWhoWasNeverProvisionedGets404() throws Exception {
        mvc.perform(get("/v1/snapshot").with(signedInAs(TestUsers.stranger())))
                .andExpect(status().isNotFound());
    }

    @Test
    void timesEachSnapshotByResultAndCountsItsRows() throws Exception {
        UUID bank = account(me, "Bank", "0.00");
        mvc.perform(as(me, income(bank, "1.00"))).andExpect(status().isCreated());
        photo(me, goal(me, bucket(me, bank, "Trip"), "10.00"));
        long okBefore = snapshots("ok");
        long notFoundBefore = snapshots("not_found");
        DistributionSummary rows = registry.find(WealthMetrics.SNAPSHOT_ROWS).summary();
        long rowsCountBefore = rows == null ? 0 : rows.count();
        double rowsTotalBefore = rows == null ? 0 : rows.totalAmount();

        mvc.perform(as(me, get("/v1/snapshot"))).andExpect(status().isOk());
        mvc.perform(get("/v1/snapshot").with(signedInAs(TestUsers.stranger()))).andExpect(status().isNotFound());

        assertThat(snapshots("ok")).isEqualTo(okBefore + 1);
        assertThat(snapshots("not_found")).isEqualTo(notFoundBefore + 1);
        rows = registry.find(WealthMetrics.SNAPSHOT_ROWS).summary();
        assertThat(rows).isNotNull();
        assertThat(rows.count()).isEqualTo(rowsCountBefore + 1);
        // One account, movement, bucket, goal and photo.
        assertThat(rows.totalAmount()).isEqualTo(rowsTotalBefore + 5);
    }

    private long snapshots(String result) {
        Timer timer = registry.find(WealthMetrics.SNAPSHOT_DURATION).tag("result", result).timer();
        return timer == null ? 0 : timer.count();
    }
}
