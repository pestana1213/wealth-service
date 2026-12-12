package com.finance.wealth_service.common;

import com.finance.wealth_service.account.entity.Account;
import com.finance.wealth_service.account.entity.User;
import com.finance.wealth_service.account.repository.AccountRepository;
import com.finance.wealth_service.account.repository.UserRepository;
import com.finance.wealth_service.observability.WealthMetrics;
import com.finance.wealth_service.support.TestUsers;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Two devices can edit the same record. An edit may carry the {@code version} of the
 * record its device saw; when the record has changed since, the edit is refused with
 * 409 and the record as it is now, so the app can show both. Without a version, an
 * edit is applied as before.
 */
@SpringBootTest
@Transactional
class VersionedEditsTests {
    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired ObjectMapper mapper;
    @Autowired MeterRegistry registry;
    MockMvc mvc;
    UUID bankId;
    UUID bucketId;

    /** Each editable record: how to make one, and two different edits of one field. */
    enum Editable {
        ACCOUNT("account", "/accounts", "name", "\"Savings\"", "\"Holidays\""),
        BUCKET("bucket", "/buckets", "name", "\"Boat\"", "\"Bike\""),
        GOAL("goal", "/goals", "goalAmount", "600.00", "700.00"),
        RECURRING("recurring", "/v1/recurring", "name", "\"Pay\"", "\"Bonus\"");

        final String record;
        final String path;
        final String field;
        final String edit;
        final String otherEdit;

        Editable(String record, String path, String field, String edit, String otherEdit) {
            this.record = record;
            this.path = path;
            this.field = field;
            this.edit = edit;
            this.otherEdit = otherEdit;
        }

        String editBody() {
            return "{\"" + field + "\":" + edit + "}";
        }

        String otherEditBody(long version) {
            return "{\"" + field + "\":" + otherEdit + ",\"version\":" + version + "}";
        }
    }

    @BeforeEach
    void setup() {
        User user = users.saveAndFlush(TestUsers.newUser("Versions"));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(user))).build();
        bankId = accounts.saveAndFlush(new Account(user.getId(), "Bank", new BigDecimal("100.00"))).getId();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsString());
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               String body) throws Exception {
        return mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(body));
    }

    /** Creates a record of the kind given and answers the create's response. */
    private JsonNode create(Editable editable) throws Exception {
        String body = switch (editable) {
            case ACCOUNT -> "{\"name\":\"Broker\"}";
            case BUCKET -> "{\"accountId\":\"" + bankId + "\",\"name\":\"House\"}";
            case GOAL -> "{\"bucketId\":\"" + bucket() + "\",\"goalAmount\":500.00}";
            case RECURRING -> "{\"name\":\"Salary\",\"toAccountId\":\"" + bankId + "\",\"transactionAmount\":10.00,"
                    + "\"category\":\"OTHER\",\"frequency\":\"WEEKLY\",\"day\":1,"
                    + "\"startsOn\":\"" + LocalDate.now() + "\",\"mode\":\"CONFIRM\"}";
        };
        return json(send(post(editable.path), body).andExpect(status().isCreated()).andReturn());
    }

    private UUID bucket() throws Exception {
        if (bucketId == null) {
            bucketId = UUID.fromString(create(Editable.BUCKET).get("id").asText());
        }
        return bucketId;
    }

    private String pathOf(Editable editable, JsonNode record) {
        return editable.path + "/" + record.get("id").asText();
    }

    private void assertField(Editable editable, JsonNode record, String expected) {
        JsonNode value = record.get(editable.field);
        if (value.isNumber()) {
            assertThat(value.decimalValue()).isEqualByComparingTo(expected);
        } else {
            assertThat(value.asText()).isEqualTo(mapper.readTree(expected).asText());
        }
    }

    private double staleEdits(Editable editable) {
        Counter counter = registry.find(WealthMetrics.STALE_EDITS).tag("record", editable.record).counter();
        return counter == null ? 0 : counter.count();
    }

    @ParameterizedTest
    @EnumSource(Editable.class)
    void aCreateAnswersTheRecordsVersion(Editable editable) throws Exception {
        assertThat(create(editable).get("version").isNumber()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(Editable.class)
    void anEditWithTheCurrentVersionIsAppliedAndMovesTheVersionOn(Editable editable) throws Exception {
        JsonNode record = create(editable);
        long version = record.get("version").asLong();

        JsonNode edited = json(send(patch(pathOf(editable, record)),
                "{\"" + editable.field + "\":" + editable.edit + ",\"version\":" + version + "}")
                .andExpect(status().isOk()).andReturn());
        assertField(editable, edited, editable.edit);
        assertThat(edited.get("version").asLong()).isGreaterThan(version);

        send(patch(pathOf(editable, record)), editable.otherEditBody(version))
                .andExpect(status().isConflict());
    }

    @ParameterizedTest
    @EnumSource(Editable.class)
    void anEditWithAnOldVersionAnswers409WithTheRecordAsItIs(Editable editable) throws Exception {
        JsonNode record = create(editable);
        send(patch(pathOf(editable, record)), editable.editBody()).andExpect(status().isOk());

        JsonNode current = json(send(patch(pathOf(editable, record)), editable.otherEditBody(0))
                .andExpect(status().isConflict())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andReturn());
        assertThat(current.get("id").asText()).isEqualTo(record.get("id").asText());
        assertField(editable, current, editable.edit);
        assertThat(current.get("version").asLong()).isGreaterThan(0);

        // The refused edit changed nothing: an edit based on the version just answered goes through.
        JsonNode edited = json(send(patch(pathOf(editable, record)),
                editable.otherEditBody(current.get("version").asLong()))
                .andExpect(status().isOk()).andReturn());
        assertField(editable, edited, editable.otherEdit);
    }

    @ParameterizedTest
    @EnumSource(Editable.class)
    void anEditWithoutAVersionIsApplied(Editable editable) throws Exception {
        JsonNode record = create(editable);
        send(patch(pathOf(editable, record)), editable.editBody()).andExpect(status().isOk());
        JsonNode edited = json(send(patch(pathOf(editable, record)),
                "{\"" + editable.field + "\":" + editable.otherEdit + "}")
                .andExpect(status().isOk()).andReturn());
        assertField(editable, edited, editable.otherEdit);
    }

    @ParameterizedTest
    @EnumSource(Editable.class)
    void aRefusedEditIsCountedByRecord(Editable editable) throws Exception {
        JsonNode record = create(editable);
        send(patch(pathOf(editable, record)), editable.editBody()).andExpect(status().isOk());
        double before = staleEdits(editable);

        send(patch(pathOf(editable, record)), editable.otherEditBody(0)).andExpect(status().isConflict());

        assertThat(staleEdits(editable)).isEqualTo(before + 1);
    }

    @Test
    void aRefusedRecurringEditIsCountedAsStaleNotInvalid() throws Exception {
        JsonNode record = create(Editable.RECURRING);
        send(patch(pathOf(Editable.RECURRING, record)), Editable.RECURRING.editBody()).andExpect(status().isOk());
        Counter stale = registry.counter(WealthMetrics.RECURRING, "operation", "update", "result", "stale");
        Counter invalid = registry.counter(WealthMetrics.RECURRING, "operation", "update", "result", "invalid");
        double staleBefore = stale.count();
        double invalidBefore = invalid.count();

        send(patch(pathOf(Editable.RECURRING, record)), Editable.RECURRING.otherEditBody(0))
                .andExpect(status().isConflict());

        assertThat(stale.count()).isEqualTo(staleBefore + 1);
        assertThat(invalid.count()).isEqualTo(invalidBefore);
    }

    @Test
    void theRecurringListCarriesEachVersion() throws Exception {
        create(Editable.RECURRING);
        mvc.perform(get("/v1/recurring"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].version").isNumber());
    }

    @Test
    void theDashboardCarriesTheVersionOfEachAccountBucketAndGoal() throws Exception {
        create(Editable.GOAL);
        mvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accounts[0].version").isNumber())
                .andExpect(jsonPath("$.accounts[0].buckets[0].version").isNumber())
                .andExpect(jsonPath("$.accounts[0].buckets[0].goals[0].version").isNumber());
    }
}
