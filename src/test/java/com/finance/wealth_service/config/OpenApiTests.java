package com.finance.wealth_service.config;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@TestPropertySource(properties = "springdoc.api-docs.enabled=true")
class OpenApiTests {
    @Autowired WebApplicationContext context;
    MockMvc mvc;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void theDeviceIsAnOptionalHeaderOnTheCallsThatRecordMovements() throws Exception {
        for (String path : new String[]{"/transactions", "/transactions/{transactionId}/reversal",
                "/v1/recurring/{recurringId}/confirm"}) {
            String parameters = "$.paths['" + path + "'].post.parameters";
            mvc.perform(get("/api-docs"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath(parameters + "[?(@.in == 'header')].name", contains("X-Device-Id")))
                    .andExpect(jsonPath(parameters + "[?(@.in == 'header')].required", contains(false)))
                    .andExpect(jsonPath(parameters + "[?(@.in == 'query')]", empty()));
        }
    }
}
