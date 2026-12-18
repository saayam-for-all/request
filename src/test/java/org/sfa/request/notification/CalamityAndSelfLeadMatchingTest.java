package org.sfa.request.notification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.sfa.request.model.entity.HelpCategory;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestFor;
import org.sfa.request.model.entity.RequestIsLeadVolunteer;
import org.sfa.request.model.entity.RequestType;
import org.sfa.request.repository.VolunteerMatchRepository;
import org.sfa.request.repository.projection.MatchedVolunteerRow;
import org.sfa.request.service.impl.MatchingRouter;
import org.sfa.request.service.impl.VolunteerMatchServiceImpl;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Issue #94: the calamity ring search and the self-lead skip, plus how they combine
 * with in-person and remote requests.
 */
class CalamityAndSelfLeadMatchingTest {

    private static final String REQUEST_ID = "REQ-1";
    private static final String REQUESTER = "SID-REQUESTER";
    private static final double RADIUS_METERS = 25000;
    private static final int MAX_VOLUNTEERS = 25;
    /** One extra row leaves room for the person being helped. */
    private static final int FETCH = MAX_VOLUNTEERS + 1;
    private static final double TWO_MILES = 3218.69;
    private static final double FIVE_MILES = 8046.72;

    private VolunteerMatchRepository repository;
    private VolunteerMatchServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(VolunteerMatchRepository.class);
        service = new VolunteerMatchServiceImpl(repository, RADIUS_METERS, TWO_MILES, FIVE_MILES);
    }

    // ---------- calamity ----------

    @Test
    void inPersonCalamitySearchesTheRingAroundTheHelpLocation() {
        when(repository.findVolunteersInRingAroundRequest(anyString(), anyString(),
                anyDouble(), anyDouble(), anyInt()))
                .thenReturn(List.of(new StubVolunteer("VOL-1", "vol1@example.org")));

        List<String> recipients =
                find(service, request("NO", true, "IN_PERSON", "SELF"));

        assertEquals(List.of("VOL-1"), recipients);
        verify(repository).findVolunteersInRingAroundRequest(
                REQUEST_ID, REQUESTER, TWO_MILES, FIVE_MILES, FETCH);
        verify(repository, never()).findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt());
        verify(repository, never()).findVolunteersByCategory(anyString(), anyString(), anyInt());
    }

    /** A request for someone else runs the same ring search as one for yourself. */
    @Test
    void calamityForSomeoneElseUsesTheSameRingSearch() {
        when(repository.findVolunteersInRingAroundRequest(anyString(), anyString(),
                anyDouble(), anyDouble(), anyInt()))
                .thenReturn(List.of());

        find(service, request("NO", true, "IN_PERSON", "OTHER"));

        verify(repository).findVolunteersInRingAroundRequest(
                REQUEST_ID, REQUESTER, TWO_MILES, FIVE_MILES, FETCH);
    }

    /** Nobody in the ring means no match. No wider search; what happens next is row 5. */
    @Test
    void emptyCalamityRingDoesNotWidenOrFallBack() {
        when(repository.findVolunteersInRingAroundRequest(anyString(), anyString(),
                anyDouble(), anyDouble(), anyInt()))
                .thenReturn(List.of());

        List<String> recipients =
                find(service, request("NO", true, "IN_PERSON", "SELF"));

        assertTrue(recipients.isEmpty());
        verify(repository, never()).findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt());
        verify(repository, never()).findVolunteersByCategory(anyString(), anyString(), anyInt());
    }

    @Test
    void inPersonWithoutCalamityStillUsesTheNormalNearbySearch() {
        when(repository.findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt())).thenReturn(List.of());

        find(service, request("NO", false, "IN_PERSON", "SELF"));

        verify(repository).findVolunteersNearRequest(REQUEST_ID, REQUESTER, RADIUS_METERS, FETCH);
        verify(repository, never()).findVolunteersInRingAroundRequest(anyString(), anyString(),
                anyDouble(), anyDouble(), anyInt());
    }

    @Test
    void remoteCalamityUsesTheSkillSearch() {
        when(repository.findVolunteersByCategory(anyString(), anyString(), anyInt())).thenReturn(List.of());

        find(service, request("NO", true, "REMOTE", "SELF"));

        verify(repository).findVolunteersByCategory("CAT-1", REQUESTER, FETCH);
        verify(repository, never()).findVolunteersInRingAroundRequest(anyString(), anyString(),
                anyDouble(), anyDouble(), anyInt());
    }

    @Test
    void customRadiiReachTheQuery() {
        VolunteerMatchServiceImpl tuned = new VolunteerMatchServiceImpl(repository, RADIUS_METERS, 1000, 4000);
        when(repository.findVolunteersInRingAroundRequest(anyString(), anyString(),
                anyDouble(), anyDouble(), anyInt()))
                .thenReturn(List.of());

        find(tuned, request("NO", true, "IN_PERSON", "SELF"), 5);

        verify(repository).findVolunteersInRingAroundRequest(REQUEST_ID, REQUESTER, 1000, 4000, 6);
    }

    @Test
    void outerRadiusMustBeBiggerThanTheExclusionZone() {
        assertThrows(IllegalArgumentException.class,
                () -> new VolunteerMatchServiceImpl(repository, RADIUS_METERS, 5000, 5000));
        assertThrows(IllegalArgumentException.class,
                () -> new VolunteerMatchServiceImpl(repository, RADIUS_METERS, -1, 5000));
    }

    // ---------- self-lead ----------

    @Test
    void selfLeadRequestsMatchNobody() {
        for (String type : new String[]{"IN_PERSON", "REMOTE"}) {
            for (Boolean calamity : new Boolean[]{true, false}) {
                List<String> recipients =
                        find(service, request("YES", calamity, type, "SELF"));
                assertTrue(recipients.isEmpty(), "self-lead " + type + " calamity=" + calamity);
            }
        }
        verifyNoInteractions(repository);
    }

    // ---------- helpers ----------

    private static Request request(String lead, Boolean calamity, String type, String requestFor) {
        Request request = new Request();
        request.setRequestId(REQUEST_ID);
        request.setCreatorId(REQUESTER);
        request.setIsCalamity(calamity);

        RequestIsLeadVolunteer leadRow = new RequestIsLeadVolunteer();
        leadRow.setReqIslead(lead);
        request.setIsLeadVolunteer(leadRow);

        RequestType typeRow = new RequestType();
        typeRow.setType(type);
        request.setRequestType(typeRow);

        RequestFor forRow = new RequestFor();
        forRow.setRequestFor(requestFor);
        request.setRequestFor(forRow);

        HelpCategory category = new HelpCategory();
        category.setCatId("CAT-1");
        request.setHelpCategory(category);
        return request;
    }

    private record StubVolunteer(String userId, String emailAddress) implements MatchedVolunteerRow {
        @Override
        public String getUserId() {
            return userId;
        }

        @Override
        public String getEmailAddress() {
            return emailAddress;
        }

        @Override
        public String getPhoneNumber() {
            return null;
        }
    }

    private static List<String> find(VolunteerMatchServiceImpl service, Request request) {
        return find(service, request, MAX_VOLUNTEERS);
    }

    private static List<String> find(VolunteerMatchServiceImpl service, Request request, int limit) {
        return service.findVolunteerIds(request, MatchingRouter.route(request), limit);
    }
}
