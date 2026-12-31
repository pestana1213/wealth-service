package com.finance.wealth_service.goal;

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
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import static com.finance.wealth_service.support.TestUsers.signedInAs;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@Transactional
class GoalPhotoTests {
    private static final int MAX_BYTES = 1_048_576;

    @Autowired WebApplicationContext context;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired BucketRepository buckets;
    @Autowired GoalRepository goals;
    @Autowired GoalPhotoRepository photos;
    @Autowired EntityManager entityManager;
    MockMvc mvc;
    UUID goalId;
    UUID otherGoalId;

    @BeforeEach
    void setup() {
        User user = users.saveAndFlush(TestUsers.newUser("Photos"));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity())
                .defaultRequest(get("/").with(signedInAs(user))).build();
        UUID accountId = accounts.saveAndFlush(new Account(user.getId(), "Bank", BigDecimal.ZERO)).getId();
        UUID bucketId = buckets.saveAndFlush(new Bucket(user.getId(), accountId, "House", BigDecimal.ZERO)).getId();
        goalId = goals.saveAndFlush(new Goal(bucketId, new BigDecimal("50.00"), null)).getId();
        otherGoalId = goals.saveAndFlush(new Goal(bucketId, new BigDecimal("70.00"), null)).getId();
    }

    private static byte[] jpeg(int size, int fill) {
        byte[] data = new byte[size];
        Arrays.fill(data, (byte) fill);
        data[0] = (byte) 0xFF;
        data[1] = (byte) 0xD8;
        data[2] = (byte) 0xFF;
        return data;
    }

    private ResultActions add(UUID goal, UUID id, byte[] data) throws Exception {
        String named = id == null ? "" : "\"id\":\"" + id + "\",";
        return mvc.perform(post("/goals/" + goal + "/photos").contentType(MediaType.APPLICATION_JSON)
                .content("{" + named + "\"data\":\"" + Base64.getEncoder().encodeToString(data) + "\"}"));
    }

    @Test
    void keepsTheBytesAndLeavesTheGoalsVersionAlone() throws Exception {
        UUID id = UUID.randomUUID();
        byte[] data = jpeg(5_000, 0xA7);
        add(goalId, id, data).andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.goalId").value(goalId.toString()))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data").doesNotExist());
        entityManager.flush();
        entityManager.clear();
        mvc.perform(get("/goals/" + goalId + "/photos/" + id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.goalId").value(goalId.toString()))
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.data").value(Base64.getEncoder().encodeToString(data)));
        assertThat(goals.findById(goalId).orElseThrow().getVersion()).isZero();
    }

    @Test
    void repeatingAnUploadKeepsOnePhoto() throws Exception {
        UUID id = UUID.randomUUID();
        add(goalId, id, jpeg(100, 1)).andExpect(status().isCreated());
        entityManager.clear();
        add(goalId, id, jpeg(100, 1)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id.toString()));
        add(goalId, id, jpeg(100, 2)).andExpect(status().isConflict());
        add(otherGoalId, id, jpeg(100, 1)).andExpect(status().isConflict());
        assertThat(photos.countByGoalId(goalId)).isEqualTo(1);
    }

    @Test
    void refusesWhatIsNotASmallJpeg() throws Exception {
        add(goalId, null, jpeg(MAX_BYTES + 1, 0)).andExpect(status().isBadRequest());
        add(goalId, null, new byte[]{(byte) 0x89, 'P', 'N', 'G'}).andExpect(status().isBadRequest());
        add(goalId, null, new byte[]{(byte) 0xFF, (byte) 0xD8}).andExpect(status().isBadRequest());
        add(goalId, null, new byte[0]).andExpect(status().isBadRequest());
        for (String body : new String[]{"{}", "{\"data\":null}", "{\"data\":\"not base64!\"}"}) {
            mvc.perform(post("/goals/" + goalId + "/photos").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest());
        }
        assertThat(photos.countByGoalId(goalId)).isZero();
        add(goalId, null, jpeg(MAX_BYTES, 0)).andExpect(status().isCreated());
    }

    @Test
    void refusesAnEleventhPhotoButStillAnswersARepeat() throws Exception {
        UUID first = UUID.randomUUID();
        add(goalId, first, jpeg(10, 0)).andExpect(status().isCreated());
        for (int i = 1; i < 10; i++) {
            add(goalId, null, jpeg(10, i)).andExpect(status().isCreated());
        }
        add(goalId, null, jpeg(10, 10)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Goal already has 10 photos"));
        add(goalId, first, jpeg(10, 0)).andExpect(status().isOk());
        add(otherGoalId, null, jpeg(10, 0)).andExpect(status().isCreated());
    }

    @Test
    void deletesOnePhoto() throws Exception {
        UUID id = UUID.randomUUID();
        UUID kept = UUID.randomUUID();
        add(goalId, id, jpeg(10, 0)).andExpect(status().isCreated());
        add(goalId, kept, jpeg(10, 1)).andExpect(status().isCreated());
        entityManager.clear();
        mvc.perform(delete("/goals/" + goalId + "/photos/" + id)).andExpect(status().isNoContent());
        mvc.perform(delete("/goals/" + goalId + "/photos/" + id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Photo not found"));
        mvc.perform(get("/goals/" + goalId + "/photos/" + id)).andExpect(status().isNotFound());
        mvc.perform(get("/goals/" + goalId + "/photos/" + kept)).andExpect(status().isOk());
    }

    @Test
    void aPhotoIsFoundOnlyThroughItsOwnGoal() throws Exception {
        UUID id = UUID.randomUUID();
        add(goalId, id, jpeg(10, 0)).andExpect(status().isCreated());
        mvc.perform(get("/goals/" + otherGoalId + "/photos/" + id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Photo not found"));
        mvc.perform(delete("/goals/" + otherGoalId + "/photos/" + id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Photo not found"));
        mvc.perform(get("/goals/" + UUID.randomUUID() + "/photos/" + id)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Goal not found"));
        add(UUID.randomUUID(), null, jpeg(10, 0)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Goal not found"));
        assertThat(photos.countByGoalId(goalId)).isEqualTo(1);
    }

    @Test
    void listingsNamePhotosOldestFirstWithoutLoadingTheirBytes() throws Exception {
        UUID older = UUID.fromString("ffffffff" + UUID.randomUUID().toString().substring(8));
        UUID newer = UUID.fromString("00000000" + UUID.randomUUID().toString().substring(8));
        add(goalId, older, jpeg(10, 0)).andExpect(status().isCreated());
        add(goalId, newer, jpeg(10, 1)).andExpect(status().isCreated());
        mvc.perform(post("/goals/" + goalId + "/completion").contentType(MediaType.APPLICATION_JSON)
                .content("{\"completedOn\":\"" + LocalDate.now() + "\"}")).andExpect(status().isCreated());
        entityManager.flush();
        entityManager.clear();
        Statistics statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
        statistics.setStatisticsEnabled(true);
        try {
            statistics.clear();
            mvc.perform(get("/goals/completed")).andExpect(status().isOk())
                    .andExpect(jsonPath("$[0].photos", contains(older.toString(), newer.toString())));
            mvc.perform(get("/v1/snapshot")).andExpect(status().isOk());
            assertThat(statistics.getEntityStatistics(GoalPhoto.class.getName()).getLoadCount()).isZero();
        } finally {
            statistics.setStatisticsEnabled(false);
        }
    }
}
