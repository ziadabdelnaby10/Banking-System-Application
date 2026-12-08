package org.bank.approval.repository;

import jakarta.persistence.criteria.Predicate;
import org.bank.approval.model.ApprovalTask;
import org.bank.common.dto.enums.ApprovalStatus;
import org.springframework.data.jpa.domain.Specification;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Composable list filters. All values are bound as parameters (no string concatenation). */
public final class ApprovalSpecifications {

    private ApprovalSpecifications() {
    }

    /** @param branchScope branch the caller is restricted to, or null when the caller may see every branch */
    public static Specification<ApprovalTask> matching(ApprovalSearchCriteria criteria, String branchScope) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (branchScope != null) {
                predicates.add(cb.equal(root.get("branchCode"), branchScope));
            }
            if (criteria.status() != null) {
                predicates.add(cb.equal(root.get("status"), criteria.status()));
            }
            if (criteria.entityType() != null) {
                predicates.add(cb.equal(root.get("entityType"), criteria.entityType()));
            }
            if (criteria.entityId() != null) {
                predicates.add(cb.equal(root.get("entityId"), criteria.entityId()));
            }
            if (criteria.action() != null) {
                predicates.add(cb.equal(root.get("action"), criteria.action()));
            }
            if (criteria.makerId() != null) {
                predicates.add(cb.equal(root.get("makerId"), criteria.makerId()));
            }
            if (criteria.policyCode() != null && !criteria.policyCode().isBlank()) {
                predicates.add(cb.equal(root.get("policyCode"), criteria.policyCode().trim()));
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

    /** The checker inbox: PENDING tasks of the caller's branch, excluding the ones the caller submitted. */
    public static Specification<ApprovalTask> inbox(String branchScope, UUID excludedMaker) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("status"), ApprovalStatus.PENDING));
            predicates.add(cb.notEqual(root.get("makerId"), excludedMaker));
            if (branchScope != null) {
                predicates.add(cb.equal(root.get("branchCode"), branchScope));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }
}
