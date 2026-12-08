package org.bank.approval.repository;

import org.bank.approval.model.ApprovalPolicy;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ApprovalPolicyRepository extends JpaRepository<ApprovalPolicy, UUID> {

    Optional<ApprovalPolicy> findByPolicyCode(String policyCode);

    List<ApprovalPolicy> findAllByOrderByPolicyCodeAsc();
}
