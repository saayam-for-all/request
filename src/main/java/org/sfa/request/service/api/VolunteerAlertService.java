package org.sfa.request.service.api;

import java.util.List;

/** Saves the in-app alerts that ask volunteers to accept or deny a request. */
public interface VolunteerAlertService {

    /** @return how many alerts were saved */
    int saveAlerts(String requestId, List<String> volunteerIds);
}
