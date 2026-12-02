package com.example.waitlist;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.util.Map;
import java.util.Set;

@SpringBootApplication
public class CourseWaitlistApplication {
    public static void main(String[] args) {
        SpringApplication.run(CourseWaitlistApplication.class, args);
    }

    @Bean
    WaitlistService waitlistService() {
        return new WaitlistService("COURSE-1", 2, "INTRO-1", Map.of(
                "L1", Set.of("INTRO-1"),
                "L2", Set.of("INTRO-1"),
                "L3", Set.of("INTRO-1"),
                "L4", Set.of(),
                "L5", Set.of("INTRO-1")
        ));
    }
}
