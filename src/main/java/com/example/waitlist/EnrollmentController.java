package com.example.waitlist;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/offerings/{offeringId}/enrollments")
public class EnrollmentController {
    private final WaitlistService service;

    EnrollmentController(WaitlistService service) {
        this.service = service;
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<Map<String, Object>> enroll(@PathVariable String offeringId, @RequestBody JsonNode body) {
        if (blank(offeringId)) return invalid("offeringId must be nonblank");
        if (body == null || !body.isObject()) return invalid("Body must be a JSON object");
        if (body.size() != 1 || !body.has("learnerId")) return invalid("Body must contain only learnerId");
        JsonNode id = body.get("learnerId");
        if (!id.isTextual() || blank(id.textValue())) return invalid("learnerId must be a nonblank string");
        return response(service.enroll(offeringId, id.textValue()));
    }

    @DeleteMapping("/{learnerId}")
    ResponseEntity<Map<String, Object>> drop(@PathVariable String offeringId, @PathVariable String learnerId) {
        if (blank(offeringId)) return invalid("offeringId must be nonblank");
        if (blank(learnerId)) return invalid("learnerId must be nonblank");
        return response(service.drop(offeringId, learnerId));
    }

    @DeleteMapping({"", "/"})
    ResponseEntity<Map<String, Object>> dropWithoutLearnerId() {
        return invalid("learnerId must be nonblank");
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException ignored) {
        return invalid("Malformed or missing JSON body");
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static ResponseEntity<Map<String, Object>> invalid(String detail) {
        return ResponseEntity.badRequest().body(Map.of(
                "code", "INVALID_INPUT", "message", "Invalid request", "details", List.of(detail)));
    }

    private static ResponseEntity<Map<String, Object>> response(WaitlistService.Result result) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", result.code());
        body.put("message", result.message());
        if (result.learnerId() != null) body.put("learnerId", result.learnerId());
        if (result.status() != null) body.put("status", result.status());
        if (result.waitlistPosition() != null) body.put("waitlistPosition", result.waitlistPosition());
        if (result.promotion() != null) {
            Map<String, Object> promotion = new LinkedHashMap<>();
            promotion.put("promoted", result.promotion().promoted());
            promotion.put("learnerId", result.promotion().learnerId());
            body.put("promotion", promotion);
        }
        return ResponseEntity.status(HttpStatusCode.valueOf(result.httpStatus())).body(body);
    }
}
