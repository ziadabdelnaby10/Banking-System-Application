package org.bank.notification.service;

import org.bank.common.dto.enums.NotificationChannel;
import org.bank.common.exception.BusinessRuleException;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.regex.Pattern;

/** Validates and normalises the recipient of a notification for its channel. */
@Component
public class RecipientPolicy {

    // Pragmatic address check; it also rules out whitespace, so CR/LF cannot reach a mail header.
    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)*\\.[A-Za-z]{2,}");

    /** Returns the trimmed, lower-case recipient or throws when it is not valid for the channel. */
    public String normalise(NotificationChannel channel, String recipient) {
        String value = recipient == null ? "" : recipient.trim().toLowerCase(Locale.ROOT);
        if (channel == NotificationChannel.EMAIL && !EMAIL.matcher(value).matches()) {
            throw new BusinessRuleException("Recipient is not a valid email address");
        }
        if (value.isEmpty()) {
            throw new BusinessRuleException("Recipient is required");
        }
        return value;
    }
}
