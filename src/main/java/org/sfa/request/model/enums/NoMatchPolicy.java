package org.sfa.request.model.enums;

/**
 * What happens when volunteer matching ends with nobody (request #94, row 5).
 *
 * <p>Both policies keep the request, set it to VOLUNTEER_NOT_FOUND and alert the
 * steward. They differ only in whether the requester is told right away. The product
 * decision is still open on request#88, so the choice is a single setting:
 * {@code saayam.matching.no-match.policy}.
 */
public enum NoMatchPolicy {

    /** BRD D2 as reported: the request stays open for the steward. The requester is not messaged. */
    STEWARD_REVIEW,

    /** Alternative raised on request#88: the requester is also told that no volunteer was found. */
    NOTIFY_REQUESTER
}
