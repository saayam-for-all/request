package org.sfa.request.repository;

import org.sfa.request.model.entity.Request;
import org.sfa.request.repository.projection.MatchedVolunteerRow;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * Finds the volunteers who should be told about a help request.
 *
 * <p>Only the skill search for remote requests is active. The two distance searches are turned
 * off, because the AWS Location Service search (request#88 row 9) replaces them.
 *
 * <p>The query does not filter on {@code users.user_status_id}: the {@code user_status}
 * lookup table has no committed seed data, so there is no verifiable "active" value
 * to filter on. Add that filter once the DB team seeds it.
 */
@Repository
public interface VolunteerMatchRepository extends JpaRepository<Request, String> {

    /**
     * Skill matching, used for REMOTE requests.
     *
     * <p>The join is meaningful because {@code user_skills.cat_id} is a foreign key to
     * {@code help_categories.cat_id} — a volunteer's "skills" are literally help-category
     * IDs. Presence of a row in {@code volunteer_details} is what makes a user a volunteer.
     */
    @Query(value = """
            SELECT u.user_id              AS "userId",
                   u.primary_email_address AS "emailAddress",
                   u.primary_phone_number  AS "phoneNumber"
            FROM virginia_dev_saayam_rdbms.user_skills us
            JOIN virginia_dev_saayam_rdbms.users u
                   ON u.user_id = us.user_id
            JOIN virginia_dev_saayam_rdbms.volunteer_details vd
                   ON vd.user_id = us.user_id
            WHERE us.cat_id = :catId
              AND u.user_id <> :requesterId
            ORDER BY u.user_id
            """, nativeQuery = true)
    List<MatchedVolunteerRow> findVolunteersByCategory(@Param("catId") String catId,
                                                       @Param("requesterId") String requesterId);

    // ---------------------------------------------------------------------------------------
    // TURNED OFF: nearby search, for IN_PERSON requests.
    //
    // What it did: found volunteers within radiusMeters of where help is needed, nearest
    // first, up to maxResults. It skipped the requester and anyone without a
    // volunteer_details row. The centre was requests.req_loc, or the requester's saved
    // location when req_loc was empty.
    //
    // Replaced by: the AWS Location Service search built by Pradnya (request#88 row 9).
    // Connect it in VolunteerMatchServiceImpl.matchByProximity.
    // ---------------------------------------------------------------------------------------
    // @Query(value = """
    //         WITH anchor AS (
    //             SELECT COALESCE(
    //                 (SELECT r.req_loc::geography
    //                    FROM virginia_dev_saayam_rdbms.requests r
    //                   WHERE r.req_id = :requestId),
    //                 (SELECT ul.curr_loc
    //                    FROM virginia_dev_saayam_rdbms.user_locations ul
    //                   WHERE ul.user_id = :requesterId)
    //             ) AS loc
    //         )
    //         SELECT u.user_id               AS "userId",
    //                u.primary_email_address AS "emailAddress",
    //                u.primary_phone_number  AS "phoneNumber"
    //         FROM anchor a
    //         JOIN virginia_dev_saayam_rdbms.volunteer_locations vl
    //                ON ST_DWithin(vl.curr_loc, a.loc, :radiusMeters)
    //         JOIN virginia_dev_saayam_rdbms.users u
    //                ON u.user_id = vl.user_id
    //         JOIN virginia_dev_saayam_rdbms.volunteer_details vd
    //                ON vd.user_id = vl.user_id
    //         WHERE a.loc IS NOT NULL
    //           AND vl.curr_loc IS NOT NULL
    //           AND u.user_id <> :requesterId
    //         ORDER BY ST_Distance(vl.curr_loc, a.loc), u.user_id
    //         LIMIT :maxResults
    //         """, nativeQuery = true)
    // List<MatchedVolunteerRow> findVolunteersNearRequest(@Param("requestId") String requestId,
    //                                                     @Param("requesterId") String requesterId,
    //                                                     @Param("radiusMeters") double radiusMeters,
    //                                                     @Param("maxResults") int maxResults);

    // ---------------------------------------------------------------------------------------
    // TURNED OFF: ring search, for in-person CALAMITY requests (issue #94).
    //
    // What it did: found volunteers between minMeters and maxMeters from where help is needed
    // (2 to 5 miles, both included), nearest first, up to maxResults. Anyone closer was
    // skipped because the calamity probably affects them too. Same centre as the nearby search.
    //
    // Replaced by: the AWS Location Service search built by Pradnya (request#88 row 9), which
    // must keep the same ring. Connect it in VolunteerMatchServiceImpl.matchCalamityRing.
    // ---------------------------------------------------------------------------------------
    // @Query(value = """
    //         WITH anchor AS (
    //             SELECT COALESCE(
    //                 (SELECT r.req_loc::geography
    //                    FROM virginia_dev_saayam_rdbms.requests r
    //                   WHERE r.req_id = :requestId),
    //                 (SELECT ul.curr_loc
    //                    FROM virginia_dev_saayam_rdbms.user_locations ul
    //                   WHERE ul.user_id = :requesterId)
    //             ) AS loc
    //         )
    //         SELECT u.user_id               AS "userId",
    //                u.primary_email_address AS "emailAddress",
    //                u.primary_phone_number  AS "phoneNumber"
    //         FROM anchor a
    //         JOIN virginia_dev_saayam_rdbms.volunteer_locations vl
    //                ON ST_DWithin(vl.curr_loc, a.loc, :maxMeters)
    //         JOIN virginia_dev_saayam_rdbms.users u
    //                ON u.user_id = vl.user_id
    //         JOIN virginia_dev_saayam_rdbms.volunteer_details vd
    //                ON vd.user_id = vl.user_id
    //         WHERE a.loc IS NOT NULL
    //           AND vl.curr_loc IS NOT NULL
    //           AND ST_Distance(vl.curr_loc, a.loc) >= :minMeters
    //           AND u.user_id <> :requesterId
    //         ORDER BY ST_Distance(vl.curr_loc, a.loc), u.user_id
    //         LIMIT :maxResults
    //         """, nativeQuery = true)
    // List<MatchedVolunteerRow> findVolunteersInRingAroundRequest(@Param("requestId") String requestId,
    //                                                             @Param("requesterId") String requesterId,
    //                                                             @Param("minMeters") double minMeters,
    //                                                             @Param("maxMeters") double maxMeters,
    //                                                             @Param("maxResults") int maxResults);
}
