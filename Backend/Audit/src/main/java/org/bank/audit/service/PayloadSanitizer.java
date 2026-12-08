package org.bank.audit.service;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Redacts sensitive values from an event payload before it is stored, so the audit trail cannot become a second
 * copy of passwords, tokens or national ids (OWASP A09). Any key that contains one of the fragments below is masked,
 * at every nesting depth.
 */
@Component
public class PayloadSanitizer {

    public static final String REDACTED = "***";

    private static final Set<String> SENSITIVE_FRAGMENTS = Set.of(
            "password", "passwd", "secret", "token", "authorization", "apikey", "nationalid", "cvv", "pin", "otp",
            "mfacode", "cardnumber", "pan");

    /** Keys are compared in lower case with {@code - _ .} removed, so {@code national_id} and {@code nationalId} match. */
    public Map<String, Object> sanitize(Map<String, Object> payload) {
        if (payload == null) {
            return Map.of();
        }
        return sanitizeMap(payload);
    }

    private Map<String, Object> sanitizeMap(Map<?, ?> source) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            String key = String.valueOf(entry.getKey());
            result.put(key, isSensitive(key) ? REDACTED : sanitizeValue(entry.getValue()));
        }
        return result;
    }

    private Object sanitizeValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return sanitizeMap(map);
        }
        if (value instanceof List<?> list) {
            List<Object> result = new ArrayList<>(list.size());
            list.forEach(item -> result.add(sanitizeValue(item)));
            return result;
        }
        return value;
    }

    private boolean isSensitive(String key) {
        String normalised = key.toLowerCase(Locale.ROOT).replaceAll("[-_.\\s]", "");
        return SENSITIVE_FRAGMENTS.stream().anyMatch(normalised::contains);
    }
}
