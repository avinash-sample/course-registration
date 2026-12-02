package com.example.waitlist;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.test.context.ContextConfiguration;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest
@ContextConfiguration(initializers = CapacityConfigurationTest.CapacityEnvironment.class)
class CapacityConfigurationTest {
    static class CapacityEnvironment implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override
        public void initialize(ConfigurableApplicationContext context) {
            context.getEnvironment().getPropertySources().addFirst(
                    new SystemEnvironmentPropertySource("test-capacity-env", Map.of("COURSE_CAPACITY", "3")));
        }
    }

    @Autowired
    private WaitlistService service;

    @Test
    void environmentCapacityOverridesPropertiesFile() {
        assertEquals("ENROLLED", service.enroll("COURSE-1", "L1").code());
        assertEquals("ENROLLED", service.enroll("COURSE-1", "L2").code());
        assertEquals("ENROLLED", service.enroll("COURSE-1", "L3").code());
        assertEquals("WAITLISTED", service.enroll("COURSE-1", "L5").code());
        assertEquals(3, service.snapshot().enrolled().size());
        assertEquals(java.util.List.of("L5"), service.snapshot().waitlist());
    }
}
