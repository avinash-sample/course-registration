package com.example.waitlist;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
class DefaultCapacityConfigurationTest {
    @Autowired
    private WaitlistService service;

    @Test
    void propertiesDefaultWaitlistsThirdEligibleLearner() {
        assertEquals("ENROLLED", service.enroll("COURSE-1", "L1").code());
        assertEquals("ENROLLED", service.enroll("COURSE-1", "L2").code());
        assertEquals("WAITLISTED", service.enroll("COURSE-1", "L3").code());
        assertEquals(2, service.snapshot().enrolled().size());
    }
}
