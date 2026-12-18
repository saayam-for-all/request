package org.sfa.request.service.api;

import java.util.List;

/** Emails the matched volunteers. Switched off by default: see {@code org.sfa.request.service.email}. */
public interface VolunteerEmailService {

    /** Returns how many emails were sent. Never throws: the website alerts are already saved. */
    int sendEmails(String requestId, List<String> volunteerIds);
}
