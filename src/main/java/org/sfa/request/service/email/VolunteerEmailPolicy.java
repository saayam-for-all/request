package org.sfa.request.service.email;

import org.sfa.request.model.entity.Request;
import org.sfa.request.repository.projection.MatchedVolunteerRow;

/**
 * PLUG-IN for request#88 row 22 (Sai Surya Prasanth): should this volunteer get an email?
 *
 * <p>Default: {@link VolunteerEmailDefaults.HasEmailAddress}, which emails anyone with an address.
 * Replace it with a {@code @Component} that reads the volunteer's channel preferences. The website alert
 * is always saved, whatever this returns, because it holds the Accept and Deny buttons.
 */
public interface VolunteerEmailPolicy {

    boolean shouldEmail(MatchedVolunteerRow volunteer, Request request);
}
