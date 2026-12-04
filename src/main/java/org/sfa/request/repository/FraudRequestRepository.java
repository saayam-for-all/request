package org.sfa.request.repository;

import org.sfa.request.model.entity.FraudRequest;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FraudRequestRepository extends JpaRepository<FraudRequest, String> {

    /**
     * How many requests by this user have already been flagged. Not used by the
     * create flow yet - it is what the attempt-based escalation in the workflow wiki
     * (1st attempt warn, 2nd attempt remove) will read.
     */
    long countByRequestUserId(String requestUserId);
}
