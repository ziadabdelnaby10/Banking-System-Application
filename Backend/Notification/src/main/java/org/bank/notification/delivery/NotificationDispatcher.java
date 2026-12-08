package org.bank.notification.delivery;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Background trigger of the delivery worker. Disable with {@code bank.notification.dispatch.enabled=false}. */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "bank.notification.dispatch", name = "enabled", havingValue = "true", matchIfMissing = true)
public class NotificationDispatcher {

    private final DeliveryProcessor processor;

    @Scheduled(fixedDelayString = "${bank.notification.dispatch.poll-interval-ms:5000}")
    void poll() {
        try {
            int attempted = processor.processDueBatch();
            if (attempted > 0) {
                log.debug("Delivery batch processed: {} notification(s)", attempted);
            }
        } catch (RuntimeException ex) {
            log.error("Delivery batch failed", ex);
        }
    }
}
