package org.sfa.request.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Lightweight request body carrying the identifiers needed to look up a request.
 * Used by endpoints that previously took these as path/query parameters
 * (deleteRequest, getAdditionalFields).
 *
 * requesterId is optional here: it is required by deleteRequest but unused by
 * getAdditionalFields, so it is left unvalidated and enforced at the service layer.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class RequestKeyDTO {

    @NotBlank(message = "Request ID cannot be blank")
    private String requestId;

    private String requesterId;
}
