package org.bank.common.security.logging;

import java.util.regex.Pattern;

/**
 * Masks secrets and personal identifiers in free-text log messages (gap X8). Patterns are deliberately
 * conservative: it is better to mask a harmless 14-digit number than to leak a national id.
 */
public final class SensitiveDataMasker {

    static final String MASK = "***";

    private static final Pattern BEARER = Pattern.compile("(?i)(bearer\\s+)[A-Za-z0-9._~+/=-]{8,}");
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]{5,}\\.[A-Za-z0-9_-]*");
    private static final Pattern KEY_VALUE = Pattern.compile(
            "(?i)(\"?(?:password|passwd|pwd|secret|client[_-]?secret|token|access[_-]?token|refresh[_-]?token|"
                    + "authorization|api[_-]?key|otp|pin|cvv)\"?\\s*[:=]\\s*\"?)([^\\s\",;&}]+)");
    private static final Pattern NATIONAL_ID = Pattern.compile("(?<!\\d)(\\d{10})(\\d{4})(?!\\d)");
    private static final Pattern CARD = Pattern.compile("(?<!\\d)(\\d{12})(\\d{4})(?!\\d)");

    private SensitiveDataMasker() {
    }

    public static String mask(String message) {
        if (message == null || message.isEmpty()) {
            return message;
        }
        String result = BEARER.matcher(message).replaceAll("$1" + MASK);
        result = JWT.matcher(result).replaceAll(MASK);
        result = KEY_VALUE.matcher(result).replaceAll("$1" + MASK);
        result = NATIONAL_ID.matcher(result).replaceAll("**********$2");
        result = CARD.matcher(result).replaceAll("************$2");
        return result;
    }
}
