package com.example.waitlist;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "test.http-boundaries=true")
@AutoConfigureMockMvc
class HttpBoundaryTest {
    private static final String URL = "/offerings/COURSE-1/enrollments";

    @Autowired MockMvc mvc;
    @Autowired WaitlistService service;

    @Test
    void unsupportedTypeEmptyBodyAndDuplicateKeysAreInvalidWithoutMutation() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("{\"learnerId\":\"L1\"}"))
                .andExpect(status().isCreated());
        var before = service.snapshot();

        mvc.perform(post(URL).contentType(MediaType.TEXT_PLAIN).content("{\"learnerId\":\"L2\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        assertEquals(before, service.snapshot());

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(""))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        assertEquals(before, service.snapshot());

        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"learnerId\":\"L2\",\"learnerId\":\"L3\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
        assertEquals(before, service.snapshot());
    }
}
