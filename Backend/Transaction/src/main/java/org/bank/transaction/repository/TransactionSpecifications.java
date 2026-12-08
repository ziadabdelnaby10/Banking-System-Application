package org.bank.transaction.repository;

import jakarta.persistence.criteria.Predicate;
import org.bank.transaction.model.Transaction;
import org.springframework.data.jpa.domain.Specification;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** Composable list filters. All values are bound as parameters (no string concatenation). */
public final class TransactionSpecifications {

    private TransactionSpecifications() {
    }

    /** @param branchScope branch the caller is restricted to, or null when the caller may see every branch */
    public static Specification<Transaction> matching(TransactionSearchCriteria criteria, String branchScope) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (branchScope != null) {
                predicates.add(cb.equal(root.get("branchCode"), branchScope));
            }
            if (criteria.status() != null) {
                predicates.add(cb.equal(root.get("status"), criteria.status()));
            }
            if (criteria.type() != null) {
                predicates.add(cb.equal(root.get("type"), criteria.type()));
            }
            if (criteria.txnRef() != null && !criteria.txnRef().isBlank()) {
                predicates.add(cb.equal(root.get("txnRef"), criteria.txnRef().trim()));
            }
            if (criteria.accountId() != null) {
                predicates.add(cb.or(cb.equal(root.get("fromAccountId"), criteria.accountId()),
                        cb.equal(root.get("toAccountId"), criteria.accountId())));
            }
            if (criteria.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<OffsetDateTime>get("createdAt"), criteria.from()));
            }
            if (criteria.to() != null) {
                predicates.add(cb.lessThan(root.<OffsetDateTime>get("createdAt"), criteria.to()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
