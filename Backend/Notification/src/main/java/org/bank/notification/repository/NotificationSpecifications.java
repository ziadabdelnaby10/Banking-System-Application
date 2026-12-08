package org.bank.notification.repository;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import org.bank.notification.model.Notification;
import org.springframework.data.jpa.domain.Specification;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Composable list filters. All values are bound as parameters (no string concatenation). */
public final class NotificationSpecifications {

    private NotificationSpecifications() {
    }

    /** @param branch only notifications of this branch (case-insensitive), or null for no branch filter */
    public static Specification<Notification> matching(NotificationSearchCriteria criteria, String branch) {
        Specification<Notification> filters = matching(criteria);
        return branch == null ? filters : filters.and((root, query, cb) ->
                cb.equal(root.get("branchCode"), branch.trim().toUpperCase(Locale.ROOT)));
    }

    public static Specification<Notification> matching(NotificationSearchCriteria criteria) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            addEquals(predicates, cb, root.get("status"), criteria.status());
            addEquals(predicates, cb, root.get("channel"), criteria.channel());
            // Recipients are stored lower-case, so an equality on the lower-cased input uses the recipient index.
            addEquals(predicates, cb, root.get("recipient"), criteria.recipient() == null ? null
                    : criteria.recipient().trim().toLowerCase(Locale.ROOT));
            addEquals(predicates, cb, root.get("templateCode"), criteria.templateCode());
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

    private static void addEquals(List<Predicate> predicates, CriteriaBuilder cb, Expression<?> path, Object value) {
        if (value == null || (value instanceof String text && text.isBlank())) {
            return;
        }
        predicates.add(cb.equal(path, value instanceof String text ? text.trim() : value));
    }
}
