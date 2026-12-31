package com.finance.wealth_service.auth;

import com.finance.wealth_service.account.AccountType;
import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.goal.entity.Goal;
import com.finance.wealth_service.goal.entity.GoalPhoto;
import com.finance.wealth_service.goal.repository.GoalPhotoRepository;
import com.finance.wealth_service.goal.repository.GoalRepository;
import com.finance.wealth_service.support.TestUsers;
import com.finance.wealth_service.transaction.entity.Transaction;
import com.finance.wealth_service.transaction.entity.TransactionCategory;
import com.finance.wealth_service.transaction.entity.TransactionType;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Every endpoint that takes an id answers 404 for another user's resource and changes nothing.
 * The intruder is signed in for every request.
 */
@SpringBootTest
@Transactional
class OwnershipTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired BucketRepository buckets;
    @Autowired GoalRepository goals;
    @Autowired GoalPhotoRepository photos;
    @Autowired TransactionRepository transactions;
    MockMvc mvc;
    User intruder;
    Account account;
    Bucket bucket;
    Goal goal;
    Transaction transaction;

    @BeforeEach
    void setup() {
        User owner = users.saveAndFlush(TestUsers.newUser("Owner"));
        intruder = users.saveAndFlush(TestUsers.newUser("Intruder"));
        account = accounts.saveAndFlush(new Account(owner.getId(), "Broker", new BigDecimal("100.00"), AccountType.INVESTMENT));
        bucket = buckets.saveAndFlush(new Bucket(owner.getId(), account.getId(), "House", BigDecimal.ZERO));
        goal = goals.saveAndFlush(new Goal(bucket.getId(), new BigDecimal("1000.00"), null));
        transaction = transactions.saveAndFlush(new Transaction(owner.getId(), null, account.getId(), null, null,
                new BigDecimal("10.00"), TransactionType.INCOME, TransactionCategory.OTHER, LocalDate.now(), "Salary"));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(intruder))).build();
    }

    @Test
    void cannotTouchAnotherUsersBucket() throws Exception {
        mvc.perform(patch("/buckets/" + bucket.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Mine\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/buckets/" + bucket.getId())).andExpect(status().isNotFound());
        Bucket unchanged = buckets.findById(bucket.getId()).orElseThrow();
        assertThat(unchanged.getName()).isEqualTo("House");
        assertThat(unchanged.isArchived()).isFalse();
    }

    @Test
    void cannotTouchAnotherUsersGoal() throws Exception {
        mvc.perform(patch("/goals/" + goal.getId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goalAmount\":1}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/goals/" + goal.getId())).andExpect(status().isNotFound());
        assertThat(goals.findById(goal.getId()).orElseThrow().getGoalAmount()).isEqualByComparingTo("1000.00");
    }

    @Test
    void cannotCompleteOrReopenAnotherUsersGoal() throws Exception {
        String completion = "{\"completedOn\":\"" + LocalDate.now() + "\"}";
        mvc.perform(post("/goals/" + goal.getId() + "/completion").contentType(MediaType.APPLICATION_JSON)
                .content(completion)).andExpect(status().isNotFound());
        assertThat(goals.findById(goal.getId()).orElseThrow().getCompletedOn()).isNull();
        goal.complete(LocalDate.now(), null);
        goals.saveAndFlush(goal);
        mvc.perform(post("/goals/" + goal.getId() + "/completion").contentType(MediaType.APPLICATION_JSON)
                .content(completion)).andExpect(status().isNotFound());
        mvc.perform(delete("/goals/" + goal.getId() + "/completion")).andExpect(status().isNotFound());
        assertThat(goals.findById(goal.getId()).orElseThrow().getCompletedOn()).isEqualTo(LocalDate.now());
        mvc.perform(get("/goals/completed")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void cannotTouchAnotherUsersPhotos() throws Exception {
        GoalPhoto photo = photos.saveAndFlush(new GoalPhoto(null, goal.getId(),
                new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF}));
        String path = "/goals/" + goal.getId() + "/photos";
        mvc.perform(get(path + "/" + photo.getId())).andExpect(status().isNotFound());
        mvc.perform(delete(path + "/" + photo.getId())).andExpect(status().isNotFound());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"data\":\"/9j/\"}"))
                .andExpect(status().isNotFound());
        assertThat(photos.countByGoalId(goal.getId())).isEqualTo(1);

        Account theirs = accounts.saveAndFlush(new Account(intruder.getId(), "Bank", BigDecimal.ZERO));
        Bucket theirBucket = buckets.saveAndFlush(new Bucket(intruder.getId(), theirs.getId(), "Car", BigDecimal.ZERO));
        Goal theirGoal = goals.saveAndFlush(new Goal(theirBucket.getId(), new BigDecimal("10.00"), null));
        mvc.perform(post("/goals/" + theirGoal.getId() + "/photos").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"id\":\"" + photo.getId() + "\",\"data\":\"/9j/\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/goals/" + theirGoal.getId() + "/photos/" + photo.getId())).andExpect(status().isNotFound());
    }

    @Test
    void cannotSeeOrValueAnotherUsersAccount() throws Exception {
        mvc.perform(get("/accounts/" + account.getId() + "/valuations")).andExpect(status().isNotFound());
        mvc.perform(post("/accounts/" + account.getId() + "/valuations").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"value\":1,\"valuedAt\":\"" + LocalDate.now() + "\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void cannotReverseAnotherUsersTransaction() throws Exception {
        long before = transactions.count();
        mvc.perform(post("/transactions/" + transaction.getId() + "/reversal")).andExpect(status().isNotFound());
        assertThat(transactions.count()).isEqualTo(before);
    }

    @Test
    void seesOnlyTheirOwnDataInListings() throws Exception {
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                // Buckets and goals live inside the accounts, so none of them leak either.
                .andExpect(jsonPath("$.accounts", hasSize(0)));
        mvc.perform(get("/accounts")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
        mvc.perform(get("/transactions")).andExpect(status().isOk()).andExpect(jsonPath("$.content", hasSize(0)));
    }
}
