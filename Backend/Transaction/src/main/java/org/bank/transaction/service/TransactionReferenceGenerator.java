package org.bank.transaction.service;

import lombok.RequiredArgsConstructor;
import org.bank.transaction.repository.TransactionRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Year;

/** Produces {@code TXN-<year>-<8 digits>} from a database sequence; unique across instances and restarts. */
@Component
@RequiredArgsConstructor
public class TransactionReferenceGenerator {

    private final TransactionRepository repository;
    private final Clock clock;

    public String next() {
        return "TXN-%d-%08d".formatted(Year.now(clock).getValue(), repository.nextReferenceNumber());
    }
}
