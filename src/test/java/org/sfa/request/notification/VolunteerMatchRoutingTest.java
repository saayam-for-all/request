package org.sfa.request.notification;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.sfa.request.model.entity.HelpCategory;
import org.sfa.request.model.entity.Request;
import org.sfa.request.model.entity.RequestType;
import org.sfa.request.model.enums.RequestTypeEnum;
import org.sfa.request.repository.VolunteerMatchRepository;
import org.sfa.request.repository.projection.MatchedVolunteerRow;
import org.sfa.request.service.impl.MatchingRouter;
import org.sfa.request.service.impl.VolunteerMatchServiceImpl;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Stage 2 of the notification flow: a notifiable request is routed to volunteers by
 * proximity when the help must be delivered in person, and by skill when it is remote.
 */
class VolunteerMatchRoutingTest {

    private static final String REQUESTER = "SID-REQUESTER";
    private static final double RADIUS_METERS = 25000;
    private static final int MAX_VOLUNTEERS = 25;
    /** One extra row leaves room for the person being helped. */
    private static final int FETCH = MAX_VOLUNTEERS + 1;

    private VolunteerMatchRepository repository;
    private VolunteerMatchServiceImpl service;

    @BeforeEach
    void setUp() {
        repository = mock(VolunteerMatchRepository.class);
        service = new VolunteerMatchServiceImpl(repository, RADIUS_METERS, 3218.69, 8046.72);
    }

    /**
     * A plain stub rather than a Mockito mock: these are built inline inside
     * {@code when(...).thenReturn(...)}, and nesting {@code when()} calls that way
     * trips Mockito's UnfinishedStubbing check.
     */
    private record StubVolunteer(String userId, String emailAddress, String phoneNumber)
            implements MatchedVolunteerRow {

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
            return phoneNumber;
        }
    }

    private static MatchedVolunteerRow volunteer(String id, String email) {
        return new StubVolunteer(id, email, null);
    }

    private static Request request(Integer typeId, String catId) {
        Request request = new Request();
        request.setRequestId("REQ-1");
        request.setCreatorId(REQUESTER);

        if (typeId != null) {
            RequestType type = new RequestType();
            type.setRequestTypeId(typeId);
            request.setRequestType(type);
        }
        if (catId != null) {
            HelpCategory category = new HelpCategory();
            category.setCatId(catId);
            request.setHelpCategory(category);
        }
        return request;
    }

    // ---------- routing ----------

    @Test
    void inPersonRequestRoutesByProximity() {
        when(repository.findVolunteersNearRequest(eq("REQ-1"), eq(REQUESTER), anyDouble(), anyInt()))
                .thenReturn(List.of(volunteer("VOL-1", "vol1@example.org")));

        find(service, request(RequestTypeEnum.IN_PERSON.getId(), "CAT-1"));

        verify(repository).findVolunteersNearRequest("REQ-1", REQUESTER, RADIUS_METERS, FETCH);
        verify(repository, never()).findVolunteersByCategory(anyString(), anyString(), anyInt());
    }

    @Test
    void remoteRequestRoutesBySkill() {
        when(repository.findVolunteersByCategory(eq("CAT-1"), eq(REQUESTER), anyInt()))
                .thenReturn(List.of(volunteer("VOL-1", "vol1@example.org")));

        find(service, request(RequestTypeEnum.REMOTE.getId(), "CAT-1"));

        verify(repository).findVolunteersByCategory("CAT-1", REQUESTER, FETCH);
        verify(repository, never()).findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt());
    }

    /** An in-person request must not fall back to skill matching when nobody is near. */
    @Test
    void inPersonRequestWithNoOneNearbyDoesNotFallBackToSkill() {
        when(repository.findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt()))
                .thenReturn(List.of());

        List<String> recipients = find(service, request(RequestTypeEnum.IN_PERSON.getId(), "CAT-1"));

        assertTrue(recipients.isEmpty());
        verify(repository, never()).findVolunteersByCategory(anyString(), anyString(), anyInt());
    }

    @Test
    void unspecifiedTypeRoutesBySkill() {
        when(repository.findVolunteersByCategory(eq("CAT-1"), eq(REQUESTER), anyInt()))
                .thenReturn(List.of(volunteer("VOL-1", "vol1@example.org")));

        find(service, request(99, "CAT-1"));

        verify(repository).findVolunteersByCategory("CAT-1", REQUESTER, FETCH);
        verify(repository, never()).findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt());
    }

    @Test
    void missingRequestTypeRoutesBySkill() {
        when(repository.findVolunteersByCategory(eq("CAT-1"), eq(REQUESTER), anyInt()))
                .thenReturn(List.of(volunteer("VOL-1", "vol1@example.org")));

        find(service, request(null, "CAT-1"));

        verify(repository).findVolunteersByCategory("CAT-1", REQUESTER, FETCH);
        verify(repository, never()).findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt());
    }

    /** The configured radius and the caller's cap are what reach the query, not hard-coded values. */
    @Test
    void proximitySearchUsesTheConfiguredRadiusAndCap() {
        VolunteerMatchServiceImpl tuned = new VolunteerMatchServiceImpl(repository, 500.0, 3218.69, 8046.72);
        when(repository.findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt()))
                .thenReturn(List.of());

        find(tuned, request(RequestTypeEnum.IN_PERSON.getId(), "CAT-1"), 3);

        ArgumentCaptor<Double> radius = ArgumentCaptor.forClass(Double.class);
        ArgumentCaptor<Integer> cap = ArgumentCaptor.forClass(Integer.class);
        verify(repository).findVolunteersNearRequest(eq("REQ-1"), eq(REQUESTER), radius.capture(), cap.capture());

        assertEquals(500.0, radius.getValue());
        assertEquals(4, cap.getValue());
    }

    // ---------- the final list (rows 13 and 14) ----------

    @Test
    void eachVolunteerAppearsOnceInSearchOrder() {
        when(repository.findVolunteersByCategory(anyString(), anyString(), anyInt()))
                .thenReturn(List.of(volunteer("VOL-2", null), volunteer("VOL-1", null), volunteer("VOL-2", null)));

        assertEquals(List.of("VOL-2", "VOL-1"), find(service, request(RequestTypeEnum.REMOTE.getId(), "CAT-1")));
    }

    @Test
    void thePersonBeingHelpedIsNeverAsked() {
        Request request = request(RequestTypeEnum.REMOTE.getId(), "CAT-1");
        request.setBeneficiaryId("SID-BENEFICIARY");
        when(repository.findVolunteersByCategory(anyString(), anyString(), anyInt()))
                .thenReturn(List.of(volunteer("SID-BENEFICIARY", null), volunteer("VOL-1", null)));

        assertEquals(List.of("VOL-1"), find(service, request));
    }

    /** The search asks for one extra, so removing the beneficiary still leaves a full list. */
    @Test
    void capsTheListAndAsksTheSearchForOneExtra() {
        when(repository.findVolunteersByCategory(anyString(), anyString(), anyInt()))
                .thenReturn(List.of(volunteer("VOL-1", null), volunteer("VOL-2", null), volunteer("VOL-3", null)));

        assertEquals(List.of("VOL-1", "VOL-2"), find(service, request(RequestTypeEnum.REMOTE.getId(), "CAT-1"), 2));
        verify(repository).findVolunteersByCategory("CAT-1", REQUESTER, 3);
    }

    @Test
    void remoteRequestWithNoHelpCategoryMatchesNobody() {
        List<String> recipients = find(service, request(RequestTypeEnum.REMOTE.getId(), null));

        assertTrue(recipients.isEmpty());
        verify(repository, never()).findVolunteersByCategory(anyString(), anyString(), anyInt());
    }

    /** Proximity matching does not need a help category; location is the criterion. */
    @Test
    void inPersonRequestWithNoHelpCategoryStillMatchesByProximity() {
        when(repository.findVolunteersNearRequest(anyString(), anyString(), anyDouble(), anyInt()))
                .thenReturn(List.of(volunteer("VOL-1", "vol1@example.org")));

        List<String> recipients = find(service, request(RequestTypeEnum.IN_PERSON.getId(), null));

        assertEquals(List.of("VOL-1"), recipients);
    }

    private static List<String> find(VolunteerMatchServiceImpl service, Request request) {
        return find(service, request, MAX_VOLUNTEERS);
    }

    private static List<String> find(VolunteerMatchServiceImpl service, Request request, int limit) {
        return service.findVolunteerIds(request, MatchingRouter.route(request), limit);
    }
}
