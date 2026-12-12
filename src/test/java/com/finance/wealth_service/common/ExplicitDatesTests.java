package com.finance.wealth_service.common;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.support.TestUsers;
import com.finance.wealth_service.transaction.repository.TransactionRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * A change made offline reaches the server later, maybe days later. The day it applies
 * to travels with it: {@code occurredAt} on a reversal, {@code occurrenceOn} on a confirm
 * or skip, {@code asOf} on a schedule change. Without them the server's today is used,
 * as before. A confirm or skip sent twice lands once.
 */
@SpringBootTest
@Transactional
class ExplicitDatesTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired TransactionRepository transactions;
    @Autowired ObjectMapper mapper;
    MockMvc mvc;
    UUID userId;
    UUID bankId;
    final LocalDate today = LocalDate.now();

    @BeforeEach
    void setup() {
        User user = users.saveAndFlush(TestUsers.newUser("Dates"));
        userId = user.getId();
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(user))).build();
        bankId = accounts.saveAndFlush(new Account(userId, "Bank", new BigDecimal("100.00"))).getId();
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               String body) throws Exception {
        return mvc.perform(body == null ? request : request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private UUID idOf(MvcResult result) throws Exception {
        return UUID.fromString(mapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
    }

    private UUID income(LocalDate on) throws Exception {
        return idOf(send(post("/transactions"), "{\"toAccountId\":\"" + bankId + "\",\"transactionAmount\":10.00,"
                + "\"category\":\"OTHER\",\"occurredAt\":\"" + on + "\"}")
                .andExpect(status().isCreated()).andReturn());
    }

    /** A weekly CONFIRM salary on today's weekday, starting {@code daysAgo} days ago. */
    private UUID weeklySince(int daysAgo) throws Exception {
        return idOf(send(post("/v1/recurring"), "{\"name\":\"Salary\",\"toAccountId\":\"" + bankId + "\","
                + "\"transactionAmount\":10.00,\"category\":\"OTHER\",\"frequency\":\"WEEKLY\","
                + "\"day\":" + today.getDayOfWeek().getValue() + ",\"startsOn\":\"" + today.minusDays(daysAgo) + "\","
                + "\"mode\":\"CONFIRM\"}")
                .andExpect(status().isCreated()).andReturn());
    }

    private ResultActions confirm(UUID recurring, LocalDate occurrence) throws Exception {
        return send(post("/v1/recurring/" + recurring + "/confirm"),
                occurrence == null ? null : "{\"occurrenceOn\":\"" + occurrence + "\"}");
    }

    private ResultActions skip(UUID recurring, LocalDate occurrence) throws Exception {
        return send(post("/v1/recurring/" + recurring + "/skip"),
                occurrence == null ? null : "{\"occurrenceOn\":\"" + occurrence + "\"}");
    }

    private void assertOnlyDueToday(UUID recurring) throws Exception {
        mvc.perform(get("/v1/recurring/due"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].recurringId").value(recurring.toString()))
                .andExpect(jsonPath("$[0].dueOn").value(today.toString()));
    }

    // Reversal

    @Test
    void aReversalWithOccurredAtIsDatedOnThatDay() throws Exception {
        UUID salary = income(today.minusDays(3));
        send(post("/transactions/" + salary + "/reversal"), "{\"occurredAt\":\"" + today.minusDays(2) + "\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.reversalOf").value(salary.toString()))
                .andExpect(jsonPath("$.occurredAt").value(today.minusDays(2).toString()));
    }

    @Test
    void aReversalWithoutOccurredAtIsDatedToday() throws Exception {
        UUID salary = income(today.minusDays(3));
        send(post("/transactions/" + salary + "/reversal"), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.occurredAt").value(today.toString()));
    }

    @Test
    void aReversalWithAnEmptyBodyIsDatedToday() throws Exception {
        UUID salary = income(today.minusDays(3));
        send(post("/transactions/" + salary + "/reversal"), "{}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.occurredAt").value(today.toString()));
    }

    @Test
    void aReversalDatedInTheFutureIsRefused() throws Exception {
        UUID salary = income(today.minusDays(3));
        send(post("/transactions/" + salary + "/reversal"), "{\"occurredAt\":\"" + today.plusDays(1) + "\"}")
                .andExpect(status().isBadRequest());
    }

    // Confirm

    @Test
    void confirmingAnOccurrenceTwiceAnswersTheFirstTransactionAndRecordsNothingMore() throws Exception {
        UUID recurring = weeklySince(7);
        UUID first = idOf(confirm(recurring, today.minusDays(7))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.occurredAt").value(today.minusDays(7).toString()))
                .andReturn());

        confirm(recurring, today.minusDays(7))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(first.toString()))
                .andExpect(jsonPath("$.occurredAt").value(today.minusDays(7).toString()));

        assertThat(transactions.findByUserId(userId)).hasSize(1);
        assertThat(accounts.findById(bankId).orElseThrow().getCurrentAmount()).isEqualByComparingTo("110.00");
        assertOnlyDueToday(recurring);
    }

    @Test
    void confirmingTheNextOccurrenceByItsDayRecordsIt() throws Exception {
        UUID recurring = weeklySince(7);
        confirm(recurring, today.minusDays(7)).andExpect(status().isCreated());
        confirm(recurring, today)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.occurredAt").value(today.toString()));
    }

    @Test
    void confirmingADayThatIsNotAnOccurrenceIsRefused() throws Exception {
        confirm(weeklySince(7), today.minusDays(3)).andExpect(status().isBadRequest());
    }

    @Test
    void confirmingAnOccurrenceNotDueYetIsRefused() throws Exception {
        confirm(weeklySince(7), today.plusDays(7)).andExpect(status().isBadRequest());
    }

    @Test
    void confirmingWithoutOccurrenceOnRecordsTheOldestDueOccurrence() throws Exception {
        confirm(weeklySince(7), null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.occurredAt").value(today.minusDays(7).toString()));
    }

    @Test
    void confirmingAnOccurrenceThatWasSkippedIsAConflict() throws Exception {
        UUID recurring = weeklySince(7);
        skip(recurring, today.minusDays(7)).andExpect(status().isNoContent());
        confirm(recurring, today.minusDays(7)).andExpect(status().isConflict());
        assertThat(transactions.findByUserId(userId)).isEmpty();
    }

    @Test
    void confirmingALaterOccurrenceWhileAnEarlierIsPendingIsAConflict() throws Exception {
        UUID recurring = weeklySince(7);
        confirm(recurring, today).andExpect(status().isConflict());
        assertThat(transactions.findByUserId(userId)).isEmpty();
    }

    // Skip

    @Test
    void skippingAnOccurrenceTwiceAnswers200AndSkipsNothingMore() throws Exception {
        UUID recurring = weeklySince(7);
        skip(recurring, today.minusDays(7)).andExpect(status().isNoContent());
        skip(recurring, today.minusDays(7)).andExpect(status().isOk());
        assertOnlyDueToday(recurring);
    }

    @Test
    void skippingADayThatIsNotAnOccurrenceIsRefused() throws Exception {
        skip(weeklySince(7), today.minusDays(3)).andExpect(status().isBadRequest());
    }

    @Test
    void skippingAnOccurrenceNotDueYetIsRefused() throws Exception {
        skip(weeklySince(7), today.plusDays(7)).andExpect(status().isBadRequest());
    }

    @Test
    void skippingWithoutOccurrenceOnSkipsTheOldestDueOccurrence() throws Exception {
        UUID recurring = weeklySince(7);
        skip(recurring, null).andExpect(status().isNoContent());
        assertOnlyDueToday(recurring);
    }

    @Test
    void skippingAnOccurrenceThatWasConfirmedIsAConflict() throws Exception {
        UUID recurring = weeklySince(7);
        confirm(recurring, today.minusDays(7)).andExpect(status().isCreated());
        skip(recurring, today.minusDays(7)).andExpect(status().isConflict());
        assertOnlyDueToday(recurring);
    }

    // Schedule change

    @Test
    void aScheduleChangeWithAsOfCountsTheNextOccurrenceFromThatDay() throws Exception {
        UUID recurring = weeklySince(14);
        int weekdayThreeDaysAgo = today.minusDays(3).getDayOfWeek().getValue();
        send(patch("/v1/recurring/" + recurring),
                "{\"day\":" + weekdayThreeDaysAgo + ",\"asOf\":\"" + today.minusDays(5) + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextOn").value(today.minusDays(3).toString()));
    }

    @Test
    void aScheduleChangeWithoutAsOfCountsTheNextOccurrenceFromToday() throws Exception {
        UUID recurring = weeklySince(14);
        int weekdayThreeDaysAgo = today.minusDays(3).getDayOfWeek().getValue();
        send(patch("/v1/recurring/" + recurring), "{\"day\":" + weekdayThreeDaysAgo + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextOn").value(today.plusDays(4).toString()));
    }

    @Test
    void aScheduleChangeAsOfAFutureDayIsRefused() throws Exception {
        UUID recurring = weeklySince(14);
        send(patch("/v1/recurring/" + recurring), "{\"day\":1,\"asOf\":\"" + today.plusDays(1) + "\"}")
                .andExpect(status().isBadRequest());
    }
}
