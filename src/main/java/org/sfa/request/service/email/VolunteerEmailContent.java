package org.sfa.request.service.email;

import org.sfa.request.model.entity.Request;
import org.sfa.request.repository.projection.MatchedVolunteerRow;

/**
 * PLUG-IN for request#88 row 21 (Sai Surya Prasanth): what the email says.
 *
 * <p>Default: {@link VolunteerEmailDefaults.PlainText}, with the subject, category and request ID but no
 * link. Replace it with a {@code @Component} that adds the link to the request and the final wording.
 */
public interface VolunteerEmailContent {

    Email build(Request request, MatchedVolunteerRow volunteer);

    record Email(String subject, String body) {
    }
}
