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
 * <p>Two strategies, picked by request type (see {@code VolunteerMatchServiceImpl}):
 * skill matching for remote requests and proximity matching for in-person ones.
 *
 * <p><b>Temporary:</b> the two distance searches are to be replaced by the AWS Location Service
 * search that Pradnya is building (request#88 row 9). Until then they run here, on PostGIS.
 *
 * <p>Neither query filters on {@code users.user_status_id}: the {@code user_status}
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
            LIMIT :maxResults
            """, nativeQuery = true)
    List<MatchedVolunteerRow> findVolunteersByCategory(@Param("catId") String catId,
                                                       @Param("requesterId") String requesterId,
                                                       @Param("maxResults") int maxResults);

    /**
     * Proximity matching, used for IN_PERSON requests.
     *
     * <p>Centred on {@code requests.req_loc}, where the help is needed. When the request has
     * no location, the requester's own saved location is used instead, also for a request
     * made for someone else (design decision, issue #94). Candidates come from
     * {@code volunteer_locations}, whose {@code curr_loc} is a
     * {@code geography(Point, 4326)} with a GIST index, so {@code ST_DWithin} is an
     * index-assisted range scan rather than a full-table distance computation.
     *
     * <p>This mirrors the query the spatial microservice runs in
     * {@code sql/find_nearest_volunteers.sql}. It is issued in-process for the same
     * reason the skill query is: the request service already reads volunteer tables
     * directly and has no HTTP client. If the spatial service later becomes the sole
     * owner of these tables, this method is the single seam to replace.
     *
     * <p><b>To be replaced</b> by Pradnya's AWS Location Service search (request#88 row 9). When it
     * is ready, call it from {@code VolunteerMatchServiceImpl.matchByProximity} and delete this query.
     *
     * @param requestId    the request, whose location is the search centre
     * @param requesterId  the requester, used as the fallback centre and to exclude self
     * @param radiusMeters outer search radius, in metres
     * @param maxResults   cap on how many volunteers are notified for one request
     */
    @Query(value = """
            WITH anchor AS (
                SELECT COALESCE(
                    (SELECT r.req_loc::geography
                       FROM virginia_dev_saayam_rdbms.requests r
                      WHERE r.req_id = :requestId),
                    (SELECT ul.curr_loc
                       FROM virginia_dev_saayam_rdbms.user_locations ul
                      WHERE ul.user_id = :requesterId)
                ) AS loc
            )
            SELECT u.user_id               AS "userId",
                   u.primary_email_address AS "emailAddress",
                   u.primary_phone_number  AS "phoneNumber"
            FROM anchor a
            JOIN virginia_dev_saayam_rdbms.volunteer_locations vl
                   ON ST_DWithin(vl.curr_loc, a.loc, :radiusMeters)
            JOIN virginia_dev_saayam_rdbms.users u
                   ON u.user_id = vl.user_id
            JOIN virginia_dev_saayam_rdbms.volunteer_details vd
                   ON vd.user_id = vl.user_id
            WHERE a.loc IS NOT NULL
              AND vl.curr_loc IS NOT NULL
              AND u.user_id <> :requesterId
            ORDER BY ST_Distance(vl.curr_loc, a.loc), u.user_id
            LIMIT :maxResults
            """, nativeQuery = true)
    List<MatchedVolunteerRow> findVolunteersNearRequest(@Param("requestId") String requestId,
                                                        @Param("requesterId") String requesterId,
                                                        @Param("radiusMeters") double radiusMeters,
                                                        @Param("maxResults") int maxResults);

    /**
     * Ring search, used for in-person CALAMITY requests (issue #94).
     *
     * <p>Volunteers very close to a calamity are probably affected by it too, so this
     * skips everyone within {@code minMeters} of the help location and returns volunteers
     * where {@code minMeters <= distance <= maxMeters}, nearest first. Both edges count,
     * matching the spatial service's {@code min_radius <= distance <= max_radius} rule.
     *
     * <p>Search centre, in order:
     * <ol>
     *   <li>{@code requests.req_loc}: the help location picked on the request form. In
     *       the live database it is {@code geometry(Point,4326)}. It is cast to
     *       {@code geography} so distances are in metres, not degrees.</li>
     *   <li>The requester's own saved location, when the request has no location. This also
     *       applies to a request made for someone else (design decision, issue #94).</li>
     * </ol>
     *
     * <p><b>To be replaced</b> by Pradnya's AWS Location Service search (request#88 row 9), which must
     * keep the same 2 to 5 mile ring. When it is ready, call it from
     * {@code VolunteerMatchServiceImpl.matchCalamityRing} and delete this query.
     */
    @Query(value = """
            WITH anchor AS (
                SELECT COALESCE(
                    (SELECT r.req_loc::geography
                       FROM virginia_dev_saayam_rdbms.requests r
                      WHERE r.req_id = :requestId),
                    (SELECT ul.curr_loc
                       FROM virginia_dev_saayam_rdbms.user_locations ul
                      WHERE ul.user_id = :requesterId)
                ) AS loc
            )
            SELECT u.user_id               AS "userId",
                   u.primary_email_address AS "emailAddress",
                   u.primary_phone_number  AS "phoneNumber"
            FROM anchor a
            JOIN virginia_dev_saayam_rdbms.volunteer_locations vl
                   ON ST_DWithin(vl.curr_loc, a.loc, :maxMeters)
            JOIN virginia_dev_saayam_rdbms.users u
                   ON u.user_id = vl.user_id
            JOIN virginia_dev_saayam_rdbms.volunteer_details vd
                   ON vd.user_id = vl.user_id
            WHERE a.loc IS NOT NULL
              AND vl.curr_loc IS NOT NULL
              AND ST_Distance(vl.curr_loc, a.loc) >= :minMeters
              AND u.user_id <> :requesterId
            ORDER BY ST_Distance(vl.curr_loc, a.loc), u.user_id
            LIMIT :maxResults
            """, nativeQuery = true)
    List<MatchedVolunteerRow> findVolunteersInRingAroundRequest(@Param("requestId") String requestId,
                                                                @Param("requesterId") String requesterId,
                                                                @Param("minMeters") double minMeters,
                                                                @Param("maxMeters") double maxMeters,
                                                                @Param("maxResults") int maxResults);

    /** Email addresses of the given users, for the volunteer emails sent after matching. */
    @Query(value = """
            SELECT u.user_id               AS "userId",
                   u.primary_email_address AS "emailAddress",
                   u.primary_phone_number  AS "phoneNumber"
            FROM virginia_dev_saayam_rdbms.users u
            WHERE u.user_id IN (:userIds)
            """, nativeQuery = true)
    List<MatchedVolunteerRow> findContactsByUserIds(@Param("userIds") List<String> userIds);
}
