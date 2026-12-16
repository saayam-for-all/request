package org.sfa.request.model.enums;

import lombok.Getter;

/** Ids match the request_types table: 0 = IN_PERSON, 1 = REMOTE. */
@Getter
public enum RequestTypeEnum {
    IN_PERSON(0),
    REMOTE(1);

    private final int id;

    RequestTypeEnum(int id) {
        this.id = id;
    }
}


