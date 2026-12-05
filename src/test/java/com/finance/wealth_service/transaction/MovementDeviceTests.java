package com.finance.wealth_service.transaction;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.support.TestUsers;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.hamcrest.Matchers.hasKey;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Requests may name the device that sends them in {@code X-Device-Id}, and the
 * history says which device recorded each movement. A request that names none,
 * or names it badly, behaves as it did before the header existed.
 */
@SpringBootTest
@Transactional
class MovementDeviceTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired ObjectMapper mapper;
    MockMvc mvc;
    UUID bankId;
    final String phone = UUID.randomUUID().toString();
    final String laptop = UUID.randomUUID().toString();

    @BeforeEach
    void setup() {
        User user = users.saveAndFlush(TestUsers.newUser("Device"));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(user))).build();
        bankId = accounts.saveAndFlush(new Account(user.getId(), "Bank", new BigDecimal("100.00"))).getId();
    }

    private MockHttpServletRequestBuilder income() {
        return post("/transactions").contentType(MediaType.APPLICATION_JSON)
                .content("{\"toAccountId\":\"" + bankId + "\",\"transactionAmount\":10.00,"
                        + "\"category\":\"OTHER\",\"occurredAt\":\"2026-10-01\"}");
    }

    private UUID idOf(MvcResult result) throws Exception {
        return UUID.fromString(mapper.readTree(result.getResponse().getContentAsString()).get("id").asText());
    }

    @Test
    void aMovementRecordsTheDeviceThatSentIt() throws Exception {
        mvc.perform(income().header("X-Device-Id", phone)).andExpect(status().isCreated());

        mvc.perform(get("/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].deviceId").value(phone));
    }

    @Test
    void aReversalRecordsTheDeviceThatAskedForIt() throws Exception {
        UUID original = idOf(mvc.perform(income().header("X-Device-Id", laptop))
                .andExpect(status().isCreated()).andReturn());

        mvc.perform(post("/transactions/" + original + "/reversal").header("X-Device-Id", phone))
                .andExpect(status().isCreated());

        mvc.perform(get("/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].reversalOf").value(original.toString()))
                .andExpect(jsonPath("$.content[0].deviceId").value(phone))
                .andExpect(jsonPath("$.content[1].deviceId").value(laptop));
    }

    @Test
    void aConfirmedOccurrenceRecordsTheDeviceThatConfirmedIt() throws Exception {
        LocalDate today = LocalDate.now();
        UUID recurring = idOf(mvc.perform(post("/v1/recurring").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Salary\",\"toAccountId\":\"" + bankId + "\","
                                + "\"transactionAmount\":10.00,\"category\":\"OTHER\",\"frequency\":\"MONTHLY\","
                                + "\"day\":" + today.getDayOfMonth() + ",\"startsOn\":\"" + today + "\","
                                + "\"mode\":\"CONFIRM\"}"))
                .andExpect(status().isCreated()).andReturn());

        mvc.perform(post("/v1/recurring/" + recurring + "/confirm").header("X-Device-Id", phone))
                .andExpect(status().isCreated());

        mvc.perform(get("/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].description").value("Salary"))
                .andExpect(jsonPath("$.content[0].deviceId").value(phone));
    }

    @Test
    void aHeaderThatIsNotAUuidIsIgnored() throws Exception {
        mvc.perform(income().header("X-Device-Id", "my phone")).andExpect(status().isCreated());

        mvc.perform(get("/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0]", hasKey("deviceId")))
                .andExpect(jsonPath("$.content[0].deviceId").value((Object) null));
    }

    @Test
    void historyListsAMovementRecordedWithoutTheHeaderWithNoDevice() throws Exception {
        mvc.perform(income()).andExpect(status().isCreated());

        mvc.perform(get("/transactions"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0]", hasKey("deviceId")))
                .andExpect(jsonPath("$.content[0].deviceId").value((Object) null));
    }
}
