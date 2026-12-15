package org.sfa.request.model.enums;

import lombok.Getter;

@Getter
public enum RequestStatusEnum {
    UNSPECIFIED(0),
    CREATED(1),
    PENDING_VOLUNTEER_ASSIGNMENT(2),
    IN_PROGRESS(3),
    COMPLETED(4),
    CANCELLED(5),
    DELETED(6),
    RATED_BY_REQUESTER(7),
    RATED_BY_VOLUNTEER(8),
    /**
     * Name only. Part 3 looks this status up by {@code req_status}, not by this
     * number. The live id is unconfirmed (#78); do not pass this value to {@code findById}.
     */
    VOLUNTEER_REASSIGNMENT(-1),
    /**
     * Name only, same rule as {@link #VOLUNTEER_REASSIGNMENT}. Issue #88 calls this
     * {@code MATCHING_VOLUNTEER}. The dev enum already uses id 2 for a different name.
     */
    MATCHING_VOLUNTEER(-2);

    private final int id;

    RequestStatusEnum(int id) {
        this.id = id;
    }
}

