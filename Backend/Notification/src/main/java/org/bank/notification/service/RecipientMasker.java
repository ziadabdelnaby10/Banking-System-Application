package org.bank.notification.service;

import org.mapstruct.Named;
import org.springframework.stereotype.Component;

/** Hides most of a recipient address in API responses (PII). Used by MapStruct mappers by qualifier only. */
@Component
public class RecipientMasker {

    public static final String QUALIFIER = "maskRecipient";

    @Named(QUALIFIER)
    public String mask(String recipient) {
        if (recipient == null || recipient.isEmpty()) {
            return recipient;
        }
        int at = recipient.indexOf('@');
        if (at <= 0) {
            return recipient.charAt(0) + "***";
        }
        return recipient.charAt(0) + "***" + recipient.substring(at);
    }
}
