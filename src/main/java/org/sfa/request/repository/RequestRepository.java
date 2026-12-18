package org.sfa.request.repository;

import org.sfa.request.model.entity.Request;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import org.sfa.request.dto.GetHelpRequestsDTO;
import org.sfa.request.dto.AdminRequestDTO;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * ClassName: RequestRepository
 * Package: org.sfa.request.repository
 * Description:
 *
 * @author Shariq
 * Create 2025/11/1 23:20
 * @version 1.0
 */
@Repository
public interface RequestRepository extends JpaRepository<Request, String> {

    @Query("SELECT r FROM Request r " +
            "WHERE r.creatorId = :creatorId " +
            "AND r.requestStatus.requestStatusId != :deletedStatusId")
    Page<Request> findAllActiveByCreatorId(
            @Param("creatorId") String creatorId,
            @Param("deletedStatusId") int deletedStatusId,
            Pageable pageable
    );

    @Query("SELECT r FROM Request r " +
            "WHERE r.requestId = :requestId " +
            "AND r.creatorId = :creatorId " +
            "AND r.requestStatus.requestStatusId != :deletedStatusId")
    Optional<Request> findActiveByRequestIdAndCreatorId(
            @Param("requestId") String requestId,
            @Param("creatorId") String creatorId,
            @Param("deletedStatusId") int deletedStatusId
    );

    @Query("SELECT r FROM Request r " +
            "WHERE r.requestId = :requestId " +
            "AND r.creatorId = :creatorId")
    Optional<Request> findByRequestIdAndCreatorIdIncludingDeleted(
            @Param("requestId") String requestId,
            @Param("creatorId") String creatorId
    );

    @Query("SELECT new org.sfa.request.dto.GetHelpRequestsDTO(" +
        "r.requestId, " +
        "r.creatorId, " +
        "r.beneficiaryId, " +
        "r.requestStatus.status, " +
        "r.requestSubject, " +
        "r.lastUpdatedAt, " +
        "r.submittedAt, " +
        "r.requestType.type, " +
        "r.helpCategory.catName, " +
        "r.helpCategory.catId, " +
        "r.requestDescription, " +
        "r.requestPriority.priority, " +
        "r.isCalamity, " +
        "r.requestFor.requestForId, " +
        "r.isLeadVolunteer.reqIsleadId) " +
        "FROM Request r " +
        "WHERE r.requestStatus.requestStatusId != :deletedStatusId " +
        "ORDER BY r.lastUpdatedAt DESC")
        Page<GetHelpRequestsDTO> findAllHelpRequests(
        @Param("deletedStatusId") int deletedStatusId,
        Pageable pageable
);

@Query("SELECT new org.sfa.request.dto.GetHelpRequestsDTO(" +
        "r.requestId, " +
        "r.requestStatus.status, " +
        "r.requestSubject, " +
        "r.lastUpdatedAt, " +
        "r.submittedAt, " +
        "r.requestType.type, " +
        "r.helpCategory.catName, " +
        "r.helpCategory.catId, " +
        "r.requestDescription, " +
        "r.requestPriority.priority, " +
        "r.isCalamity) " +
        "FROM Request r " +
        "WHERE r.creatorId = :userId " +
        "AND r.requestStatus.requestStatusId != :deletedStatusId " +
        "ORDER BY r.lastUpdatedAt DESC")
        Page<GetHelpRequestsDTO> findHelpRequestsByUserId(
        @Param("userId") String userId,
        @Param("deletedStatusId") int deletedStatusId,
        Pageable pageable
);

@Query("SELECT new org.sfa.request.dto.AdminRequestDTO(" +
        "r.requestId, " +
        "r.requestSubject, " +
        "r.creatorId, " +
        "r.beneficiaryId, " +
        "r.leadVolunteerId, " +
        "r.helpCategory.catName, " +
        "r.requestStatus.status, " +
        "r.requestPriority.priority, " +
        "r.lastUpdatedAt) " +
        "FROM Request r " +
        "WHERE r.requestStatus.requestStatusId != :deletedStatusId " +
        "ORDER BY r.lastUpdatedAt DESC")
Page<AdminRequestDTO> findAdminRequests(
        @Param("deletedStatusId") int deletedStatusId,
        Pageable pageable
);

@Modifying
@Query("""
    UPDATE Request r
    SET r.leadVolunteerId = :volunteerId,
        r.requestStatus = (
            SELECT rs
            FROM RequestStatus rs
            WHERE rs.requestStatusId = 3
        ),
        r.lastUpdatedAt = CURRENT_TIMESTAMP
    WHERE r.requestId = :requestId
      AND r.requestStatus.requestStatusId = 2
      AND r.leadVolunteerId IS NULL
    """)
int assignLeadVolunteerIfUnassigned(
        @Param("requestId") String requestId,
        @Param("volunteerId") String volunteerId
);

/**
 * Request #94, row 5. Moves a request that is still waiting for a volunteer to
 * VOLUNTEER_NOT_FOUND. The WHERE clause makes this and a volunteer's Accept
 * mutually exclusive: whichever runs first wins, and the other updates no row.
 *
 * @return 1 if the request was moved, 0 if it was not waiting (or does not exist)
 */
@Modifying
@Query("""
    UPDATE Request r
    SET r.requestStatus = (
            SELECT rs
            FROM RequestStatus rs
            WHERE rs.requestStatusId = :notFoundStatusId
        ),
        r.lastUpdatedAt = CURRENT_TIMESTAMP
    WHERE r.requestId = :requestId
      AND r.requestStatus.requestStatusId = :matchingStatusId
      AND r.leadVolunteerId IS NULL
    """)
int markVolunteerNotFoundIfUnassigned(
        @Param("requestId") String requestId,
        @Param("matchingStatusId") int matchingStatusId,
        @Param("notFoundStatusId") int notFoundStatusId
);

}
