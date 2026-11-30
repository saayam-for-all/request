package org.sfa.request.model.enums;

import lombok.Getter;

@Getter
public enum RequestStatusEnum {
    CREATED(0),
    MATCHING_VOLUNTEER(1),
    IN_PROGRESS(2),
    RESOLVED(3),
    CANCELLED(4),
    DELETED(5),
    RATED_BY_REQUESTER(6),
    RATED_BY_VOLUNTEER(7),
    VOLUNTEER_NOT_FOUND(8),
    VOLUNTEER_REASSIGNMENT(9);

    private final int id;

    RequestStatusEnum(int id) {
        this.id = id;
    }
}

