package com.example.waitlist;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class EnrollmentControllerTest {
    private static final String URL = "/offerings/COURSE-1/enrollments";
    private WaitlistService service;
    private MockMvc mvc;

    @BeforeEach
    void freshState() {
        service = new WaitlistService("COURSE-1", 1, "INTRO-1", Map.of(
                "L1", Set.of("INTRO-1"), "L2", Set.of("INTRO-1"),
                "L3", Set.of("INTRO-1"), "L4", Set.of()));
        mvc = standaloneSetup(new EnrollmentController(service)).build();
    }

    private void postLearner(String learner) throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                .content("{\"learnerId\":\"" + learner + "\"}"));
    }

    @Test
    void enrollmentDuplicateAndPromotionResponses() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"learnerId\":\"L1\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("ENROLLED"))
                .andExpect(jsonPath("$.message").isNotEmpty()).andExpect(jsonPath("$.learnerId").value("L1"))
                .andExpect(jsonPath("$.status").value("ENROLLED"));
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"learnerId\":\"L1\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("ALREADY_ENROLLED"));
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"learnerId\":\"L2\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.code").value("WAITLISTED"))
                .andExpect(jsonPath("$.status").value("WAITLISTED"))
                .andExpect(jsonPath("$.waitlistPosition").value(1));
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"learnerId\":\"L2\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("ALREADY_WAITLISTED"))
                .andExpect(jsonPath("$.waitlistPosition").value(1));
        mvc.perform(delete(URL + "/L2"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENROLLED"));
        mvc.perform(delete(URL + "/L1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("DROPPED"))
                .andExpect(jsonPath("$.promotion.promoted").value(true))
                .andExpect(jsonPath("$.promotion.learnerId").value("L2"));
        mvc.perform(delete(URL + "/L1"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("NOT_ENROLLED"));
        assertEquals(Set.of("L2"), service.snapshot().enrolled());
        assertEquals(java.util.List.of(), service.snapshot().waitlist());
    }

    @Test
    void prerequisiteAndUnfilledDropResponses() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"learnerId\":\"L4\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("PREREQUISITE_NOT_MET"))
                .andExpect(jsonPath("$.learnerId").value("L4"));
        postLearner("L1");
        mvc.perform(delete(URL + "/L1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value("DROPPED"))
                .andExpect(jsonPath("$.promotion.promoted").value(false))
                .andExpect(jsonPath("$.promotion.learnerId").value(org.hamcrest.Matchers.nullValue()));
        assertEquals(Set.of(), service.snapshot().enrolled());
    }

    @Test
    void malformedAndInvalidBodiesDoNotChangeState() throws Exception {
        postLearner("L1");
        postLearner("L2");
        var before = service.snapshot();
        for (String body : new String[]{"{", "[]", "null", "{}", "{\"learnerId\":\" \"}",
                "{\"learnerId\":123}", "{\"learnerId\":\"L3\",\"extra\":true}"}) {
            mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.message").isNotEmpty())
                    .andExpect(jsonPath("$.details").isArray());
            assertEquals(before, service.snapshot(), "body: " + body);
        }
    }

    @Test
    void unknownIdsDoNotChangeState() throws Exception {
        postLearner("L1");
        var before = service.snapshot();
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"learnerId\":\"L999\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("UNKNOWN_LEARNER"));
        mvc.perform(delete(URL + "/L999"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("UNKNOWN_LEARNER"));
        mvc.perform(post("/offerings/OTHER/enrollments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"learnerId\":\"L2\"}"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("UNKNOWN_OFFERING"));
        mvc.perform(delete("/offerings/OTHER/enrollments/L1"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("UNKNOWN_OFFERING"));
        assertEquals(before, service.snapshot());
    }

    @Test
    void missingDropLearnerIdReturnsInvalidInputWithoutMutation() throws Exception {
        postLearner("L1");
        postLearner("L2");
        var before = service.snapshot();
        mvc.perform(delete(URL))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.message").isNotEmpty())
                .andExpect(jsonPath("$.details").isArray());
        assertEquals(before, service.snapshot());
    }
}
