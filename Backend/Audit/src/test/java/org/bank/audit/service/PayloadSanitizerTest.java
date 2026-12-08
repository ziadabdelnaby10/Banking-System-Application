package org.bank.audit.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class PayloadSanitizerTest {

    private final PayloadSanitizer sanitizer = new PayloadSanitizer();

    @Test
    @SuppressWarnings("unchecked")
    void masksSensitiveKeysAtEveryDepthAndKeepsTheRest() {
        Map<String, Object> payload = Map.of(
                "newStatus", "FROZEN",
                "password", "p4ssw0rd!",
                "customer", Map.of("national_id", "29801010101010", "name", "Mona"),
                "devices", List.of(Map.of("accessToken", "abc", "label", "phone")));

        Map<String, Object> result = sanitizer.sanitize(payload);

        assertThat(result).containsEntry("newStatus", "FROZEN").containsEntry("password", PayloadSanitizer.REDACTED);
        Map<String, Object> customer = (Map<String, Object>) result.get("customer");
        assertThat(customer).containsEntry("national_id", PayloadSanitizer.REDACTED).containsEntry("name", "Mona");
        Map<String, Object> device = ((List<Map<String, Object>>) result.get("devices")).get(0);
        assertThat(device).containsEntry("accessToken", PayloadSanitizer.REDACTED).containsEntry("label", "phone");
    }

    @Test
    void nullPayloadBecomesEmpty() {
        assertThat(sanitizer.sanitize(null)).isEmpty();
    }
}
