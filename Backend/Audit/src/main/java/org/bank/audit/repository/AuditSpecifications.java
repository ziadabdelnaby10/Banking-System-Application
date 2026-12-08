package org.bank.audit.repository;

import jakarta.persistence.criteria.Predicate;
import org.bank.audit.model.AuditLog;
import org.springframework.data.jpa.domain.Specification;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

/** Composable list filters. All values are bound as parameters (no string concatenation). */
public final class AuditSpecifications {

    private AuditSpecifications() {
    }

    /** @param branch only records of this branch (case-insensitive), or null for no branch filter */
    public static Specification<AuditLog> matching(AuditSearchCriteria criteria, String branch) {
        Specification<AuditLog> filters = matching(criteria);
        return branch == null ? filters
                : filters.and((root, query, cb) -> cb.equal(root.get("branchCode"), branch.trim().toUpperCase(java.util.Locale.ROOT)));
    }

    public static Specification<AuditLog> matching(AuditSearchCriteria criteria) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            addEquals(predicates, cb, root.get("entityType"), criteria.entityType());
            addEquals(predicates, cb, root.get("entityId"), criteria.entityId());
            addEquals(predicates, cb, root.get("actorId"), criteria.actorId());
            addEquals(predicates, cb, root.get("action"), criteria.action());
            addEquals(predicates, cb, root.get("sourceService"), criteria.sourceService());
            addEquals(predicates, cb, root.get("correlationId"), criteria.correlationId());
            if (criteria.from() != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.<OffsetDateTime>get("createdAt"), criteria.from()));
            }
            if (criteria.to() != null) {
                predicates.add(cb.lessThan(root.<OffsetDateTime>get("createdAt"), criteria.to()));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static void addEquals(List<Predicate> predicates, jakarta.persistence.criteria.CriteriaBuilder cb,
                                  jakarta.persistence.criteria.Expression<?> path, Object value) {
        if (value == null || (value instanceof String text && text.isBlank())) {
            return;
        }
        predicates.add(cb.equal(path, value instanceof String text ? text.trim() : value));
    }
}
