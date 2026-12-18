package org.sfa.request.repository;

import org.sfa.request.model.entity.WorkflowTaskToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface WorkflowTaskTokenRepository extends JpaRepository<WorkflowTaskToken, Long> {

    List<WorkflowTaskToken> findByRequestIdAndPurposeAndConsumedFalse(String requestId, String purpose);

    Optional<WorkflowTaskToken> findFirstByRequestIdAndPurposeAndConsumedFalseOrderByCreatedAtDesc(
            String requestId, String purpose);
}