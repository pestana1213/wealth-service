package com.finance.wealth_service.common;

import com.finance.wealth_service.account.AccountType;
import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.support.TestUsers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every create takes an optional id chosen by the client, and a repeat lands once
 * (plan 3, S1). The same rules for each create endpoint, as the app's contract
 * tests check them.
 */
@SpringBootTest
@Transactional
class ClientIdEndpointsTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired BucketRepository buckets;
    MockMvc mvc;
    Owner me;
    Owner other;

    /** A user and what their creates refer to. */
    record Owner(User user, UUID account, UUID bucket, UUID broker) {}

    /** One create endpoint: a body, and the same create with other content. */
    record Create(String name, String path, String body, String changed) {}

    private Owner owner(String name) {
        User user = users.saveAndFlush(TestUsers.newUser(name));
        UUID account = accounts.saveAndFlush(new Account(user.getId(), "Bank", new BigDecimal("100.00"))).getId();
        UUID bucket = buckets.saveAndFlush(new Bucket(user.getId(), account, "House", new BigDecimal("20.00"))).getId();
        UUID broker = accounts.saveAndFlush(
                new Account(user.getId(), "Broker", new BigDecimal("1000.00"), AccountType.INVESTMENT)).getId();
        return new Owner(user, account, bucket, broker);
    }

    @BeforeEach
    void setup() {
        me = owner("João");
        other = owner("Maria");
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static List<Create> creates(Owner owner) {
        String today = LocalDate.now().toString();
        String tomorrow = LocalDate.now().plusDays(1).toString();
        return List.of(
                new Create("account", "/accounts",
                        "\"name\":\"Main\",\"type\":\"SAVINGS\",\"currentAmount\":\"10.00\"",
                        "\"name\":\"Other\",\"type\":\"SAVINGS\",\"currentAmount\":\"10.00\""),
                new Create("bucket", "/buckets",
                        "\"accountId\":\"" + owner.account() + "\",\"name\":\"Car\",\"currentAmount\":\"0.00\"",
                        "\"accountId\":\"" + owner.account() + "\",\"name\":\"Boat\",\"currentAmount\":\"0.00\""),
                new Create("goal", "/goals",
                        "\"bucketId\":\"" + owner.bucket() + "\",\"goalAmount\":\"500.00\"",
                        "\"bucketId\":\"" + owner.bucket() + "\",\"goalAmount\":\"600.00\""),
                new Create("transaction", "/transactions",
                        "\"toAccountId\":\"" + owner.account() + "\",\"transactionAmount\":\"100.00\","
                                + "\"category\":\"OTHER\",\"occurredAt\":\"" + today + "\",\"description\":\"Salary\"",
                        "\"toAccountId\":\"" + owner.account() + "\",\"transactionAmount\":\"150.00\","
                                + "\"category\":\"OTHER\",\"occurredAt\":\"" + today + "\",\"description\":\"Salary\""),
                new Create("recurring", "/v1/recurring",
                        "\"name\":\"Rent\",\"fromAccountId\":\"" + owner.account() + "\",\"transactionAmount\":\"700.00\","
                                + "\"category\":\"HOUSE\",\"frequency\":\"MONTHLY\",\"day\":1,"
                                + "\"startsOn\":\"" + tomorrow + "\",\"mode\":\"CONFIRM\"",
                        "\"name\":\"Rent\",\"fromAccountId\":\"" + owner.account() + "\",\"transactionAmount\":\"750.00\","
                                + "\"category\":\"HOUSE\",\"frequency\":\"MONTHLY\",\"day\":1,"
                                + "\"startsOn\":\"" + tomorrow + "\",\"mode\":\"CONFIRM\""),
                // One valuation per account and date already exists as a rule, so the
                // changed content moves the date: otherwise that rule would answer 409.
                new Create("valuation", "/accounts/" + owner.broker() + "/valuations",
                        "\"value\":\"1200.00\",\"valuedAt\":\"" + today + "\"",
                        "\"value\":\"1200.00\",\"valuedAt\":\"" + LocalDate.now().minusDays(1) + "\""));
    }

    private ResultActions send(User as, String path, UUID id, String fields) throws Exception {
        String body = "{" + (id == null ? "" : "\"id\":\"" + id + "\",") + fields + "}";
        return mvc.perform(post(path).with(signedInAs(as)).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** A rule, run against one endpoint by two fresh owners: the dynamic tests share one transaction. */
    private interface Rule {
        void check(Create mine, Create theirs, Owner me, Owner other) throws Exception;
    }

    @TestFactory
    Stream<DynamicTest> everyCreateFollowsTheRules() {
        Rule createsUnderTheId = (create, _, me, _) -> {
            UUID id = UUID.randomUUID();
            send(me.user(), create.path(), id, create.body())
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.id").value(id.toString()));
        };
        Rule repeatAnswers200 = (create, _, me, _) -> {
            UUID id = UUID.randomUUID();
            send(me.user(), create.path(), id, create.body()).andExpect(status().isCreated());
            send(me.user(), create.path(), id, create.body())
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.id").value(id.toString()));
        };
        Rule otherContentAnswers409 = (create, _, me, _) -> {
            UUID id = UUID.randomUUID();
            send(me.user(), create.path(), id, create.body()).andExpect(status().isCreated());
            send(me.user(), create.path(), id, create.changed()).andExpect(status().isConflict());
        };
        Rule anotherUsersIdAnswers404 = (create, theirs, me, other) -> {
            UUID id = UUID.randomUUID();
            send(me.user(), create.path(), id, create.body()).andExpect(status().isCreated());
            send(other.user(), theirs.path(), id, theirs.body()).andExpect(status().isNotFound());
        };
        List<Map.Entry<String, Rule>> rules = List.of(
                Map.entry("an id creates the record under that id", createsUnderTheId),
                Map.entry("the same id and content again answers 200", repeatAnswers200),
                Map.entry("the same id with other content answers 409", otherContentAnswers409),
                Map.entry("another user's id answers 404", anotherUsersIdAnswers404));
        int endpoints = creates(me).size();
        return Stream.iterate(0, i -> i + 1).limit(endpoints).flatMap(i -> rules.stream().map(rule ->
                DynamicTest.dynamicTest(creates(me).get(i).name() + ": " + rule.getKey(), () -> {
                    Owner mine = owner("João");
                    Owner theirs = owner("Maria");
                    rule.getValue().check(creates(mine).get(i), creates(theirs).get(i), mine, theirs);
                })));
    }

    @Test
    void aMovementSentTwiceMovesTheMoneyOnce() throws Exception {
        UUID id = UUID.randomUUID();
        String salary = "\"toAccountId\":\"" + me.account() + "\",\"transactionAmount\":\"100.00\","
                + "\"category\":\"OTHER\",\"occurredAt\":\"" + LocalDate.now() + "\"";
        send(me.user(), "/transactions", id, salary).andExpect(status().isCreated());
        send(me.user(), "/transactions", id, salary).andExpect(status().isOk());
        assertThat(accounts.findById(me.account()).orElseThrow().getCurrentAmount()).isEqualByComparingTo("200.00");
    }

    /** The stored movement keeps the bucket's account as well; the request named only the bucket. */
    @Test
    void aMovementFromABucketIsRecognisedWhenRepeated() throws Exception {
        UUID id = UUID.randomUUID();
        String spend = "\"fromBucketId\":\"" + me.bucket() + "\",\"transactionAmount\":\"5.00\","
                + "\"category\":\"HOUSE\",\"occurredAt\":\"" + LocalDate.now() + "\"";
        send(me.user(), "/transactions", id, spend).andExpect(status().isCreated());
        send(me.user(), "/transactions", id, spend).andExpect(status().isOk());
        assertThat(buckets.findById(me.bucket()).orElseThrow().getCurrentAmount()).isEqualByComparingTo("15.00");
    }
}
