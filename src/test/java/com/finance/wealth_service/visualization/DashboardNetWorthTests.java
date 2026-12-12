package com.finance.wealth_service.visualization;

import com.finance.wealth_service.support.TestUsers;
import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import com.finance.wealth_service.account.AccountType;
import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.bucket.entity.Bucket;
import com.finance.wealth_service.bucket.repository.BucketRepository;
import com.finance.wealth_service.valuation.entity.AccountValuation;
import com.finance.wealth_service.valuation.repository.AccountValuationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class DashboardNetWorthTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired AccountValuationRepository valuations;
    @Autowired BucketRepository buckets;
    MockMvc mvc;
    User user;
    UUID userId;
    UUID bankId;
    UUID brokerId;

    @BeforeEach
    void setup() {
        user = users.saveAndFlush(TestUsers.newUser("Net worth"));
        userId = user.getId();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(user))).build();
        bankId = accounts.saveAndFlush(new Account(userId, "Bank", new BigDecimal("100.00"))).getId();
        brokerId = accounts.saveAndFlush(
                new Account(userId, "Broker", new BigDecimal("1000.00"), AccountType.INVESTMENT)).getId();
    }

    private void record(String value, String invested, String date) {
        valuations.saveAndFlush(new AccountValuation(brokerId, new BigDecimal(value),
                new BigDecimal(invested), LocalDate.parse(date)));
    }

    @Test
    void countsAnInvestmentAccountAtItsLatestValuation() throws Exception {
        record("1100.00", "1000.00", "2026-09-01");
        record("1250.50", "1000.00", "2026-10-01");
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                // Bank 100 plus broker 1000 contributed.
                .andExpect(jsonPath("$.totalAmount").value(1100.00))
                // Bank 100 at its balance plus broker 1250.50 at its valuation.
                .andExpect(jsonPath("$.marketAmount").value(1350.50))
                .andExpect(jsonPath("$.marketGain").value(250.50));
    }

    @Test
    void countsMoneyMovedInAfterTheLatestValuationAtCost() throws Exception {
        record("1250.50", "1000.00", "2026-10-01");
        // Moves 50 from the bank into the broker after the valuation.
        Account bank = accounts.findById(bankId).orElseThrow();
        bank.setCurrentAmount(new BigDecimal("50.00"));
        accounts.saveAndFlush(bank);
        Account broker = accounts.findById(brokerId).orElseThrow();
        broker.setCurrentAmount(new BigDecimal("1050.00"));
        accounts.saveAndFlush(broker);
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalAmount").value(1100.00))
                // Bank 50 plus valuation 1250.50 plus the 50 not yet valued.
                .andExpect(jsonPath("$.marketAmount").value(1350.50))
                .andExpect(jsonPath("$.marketGain").value(250.50));
    }

    @Test
    void countsAnAccountWithoutValuationAtItsBalance() throws Exception {
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.marketAmount").value(1100.00))
                .andExpect(jsonPath("$.marketGain").value(0));
    }

    @Test
    void reportsALossWhenTheMarketIsBelowWhatWentIn() throws Exception {
        record("800.00", "1000.00", "2026-10-01");
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.marketAmount").value(900.00))
                .andExpect(jsonPath("$.marketGain").value(-200.00));
    }

    @Test
    void showsTheLatestValueAndInvestedAmountOnTheAccountItself() throws Exception {
        record("1250.50", "1000.00", "2026-10-01");
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                // Accounts come ordered by name, Bank before Broker.
                .andExpect(jsonPath("$.accounts[0].id").value(bankId.toString()))
                .andExpect(jsonPath("$.accounts[0].marketValue").value((Object) null))
                .andExpect(jsonPath("$.accounts[1].id").value(brokerId.toString()))
                .andExpect(jsonPath("$.accounts[1].marketValue").value(1250.50))
                .andExpect(jsonPath("$.accounts[1].investedMoney").value(1000.00));
    }

    @Test
    void nestsEachBucketInsideItsAccount() throws Exception {
        UUID houseId = buckets.saveAndFlush(new Bucket(userId, bankId, "House", new BigDecimal("30.00"))).getId();
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[0].buckets[0].id").value(houseId.toString()))
                .andExpect(jsonPath("$.accounts[0].allocatedAmount").value(30.00))
                .andExpect(jsonPath("$.accounts[0].availableAmount").value(70.00))
                .andExpect(jsonPath("$.accounts[1].buckets").isEmpty())
                .andExpect(jsonPath("$.accounts[1].allocatedAmount").value(0))
                .andExpect(jsonPath("$.accounts[1].availableAmount").value(1000.00))
                .andExpect(jsonPath("$.allocatedAmount").value(30.00))
                .andExpect(jsonPath("$.availableAmount").value(1070.00));
    }

    @Test
    void showsAnAccountWhoseBucketsClaimMoreThanItHolds() throws Exception {
        buckets.saveAndFlush(new Bucket(userId, bankId, "House", new BigDecimal("150.00")));
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[0].allocatedAmount").value(150.00))
                .andExpect(jsonPath("$.accounts[0].availableAmount").value(-50.00));
    }
}
