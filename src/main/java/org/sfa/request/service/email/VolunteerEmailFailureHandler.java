package org.sfa.request.service.email;

import org.sfa.request.repository.projection.MatchedVolunteerRow;

/**
 * PLUG-IN for request#88 row 17 (Sathvik): what happens when one email fails, for example a bad address.
 *
 * <p>The volunteer is always skipped and the others still get their email, as agreed on the call with
 * Rao. Default: {@link VolunteerEmailDefaults.LogAndSkip}, which only logs it. Replace it with a
 * {@code @Component} that also records the volunteer so a steward can check their details.
 * It must not throw.
 */
public interface VolunteerEmailFailureHandler {

    void onFailure(String requestId, MatchedVolunteerRow volunteer, Exception error);
}
