package com.finance.wealth_service.visualization;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.goal.entity.Goal;
import com.finance.wealth_service.goal.repository.GoalRepository;
import com.finance.wealth_service.support.TestUsers;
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
import java.util.UUID;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class CompletedGoalViewsTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired BucketRepository buckets;
    @Autowired GoalRepository goals;
    MockMvc mvc;
    UUID spentId;
    UUID openId;

    @BeforeEach
    void setup() {
        User user = users.saveAndFlush(TestUsers.newUser("Completed goals"));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(user))).build();
        UUID bankId = accounts.saveAndFlush(
                new Account(user.getId(), "Bank", new BigDecimal("1000.00"))).getId();
        UUID tripId = buckets.saveAndFlush(
                new Bucket(user.getId(), bankId, "Trip", new BigDecimal("300.00"))).getId();
        spentId = goals.saveAndFlush(new Goal(tripId, new BigDecimal("200.00"), null)).getId();
        openId = goals.saveAndFlush(new Goal(tripId, new BigDecimal("900.00"), null)).getId();
    }

    private void complete(String expense) throws Exception {
        mvc.perform(post("/goals/" + spentId + "/completion").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"completedOn\":\"" + LocalDate.now() + "\"" + expense + "}"))
                .andExpect(status().isCreated());
    }

    @Test
    void leavesACompletedGoalOutAndKeepsTheOtherGoalsOfItsBucket() throws Exception {
        complete("");
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[0].buckets[0].goals[*].id", contains(openId.toString())));
        mvc.perform(get("/accounts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].buckets[0].goals[*].id", contains(openId.toString())));
    }

    @Test
    void totalsFallByTheExpenseOfACompletion() throws Exception {
        mvc.perform(get("/dashboard"))
                .andExpect(jsonPath("$.totalAmount").value(1000.00))
                .andExpect(jsonPath("$.allocatedAmount").value(300.00));

        complete(",\"expense\":{\"amount\":\"180.50\",\"category\":\"OTHER\"}");

        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(819.50))
                .andExpect(jsonPath("$.allocatedAmount").value(119.50))
                .andExpect(jsonPath("$.availableAmount").value(700.00))
                .andExpect(jsonPath("$.marketAmount").value(819.50))
                .andExpect(jsonPath("$.accounts[0].currentAmount").value(819.50))
                .andExpect(jsonPath("$.accounts[0].buckets[0].currentAmount").value(119.50));
    }
}
