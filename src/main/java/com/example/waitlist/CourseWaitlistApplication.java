package com.example.waitlist;

import com.fasterxml.jackson.core.StreamReadFeature;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;

import java.util.Map;
import java.util.Set;

@SpringBootApplication
public class CourseWaitlistApplication {
    public static void main(String[] args) {
        SpringApplication.run(CourseWaitlistApplication.class, args);
    }

    @Bean
    WaitlistService waitlistService(@Value("${course.capacity:2}") int capacity) {
        return new WaitlistService("COURSE-1", capacity, "INTRO-1", Map.of(
                "L1", Set.of("INTRO-1"),
                "L2", Set.of("INTRO-1"),
                "L3", Set.of("INTRO-1"),
                "L4", Set.of(),
                "L5", Set.of("INTRO-1")
        ));
    }

    @Bean
    Jackson2ObjectMapperBuilderCustomizer rejectDuplicateJsonKeys() {
        return builder -> builder.featuresToEnable(StreamReadFeature.STRICT_DUPLICATE_DETECTION.mappedFeature());
    }
}
