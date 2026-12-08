package org.bank.common.security.logging;

import ch.qos.logback.classic.pattern.MessageConverter;
import ch.qos.logback.classic.spi.ILoggingEvent;

/** Logback conversion word {@code %maskedMsg}: the formatted log message with secrets and ids masked. */
public class SensitiveDataMaskingConverter extends MessageConverter {

    @Override
    public String convert(ILoggingEvent event) {
        return SensitiveDataMasker.mask(super.convert(event));
    }
}
