package org.sfa.request.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request body for deleteRequest. The frontend sends the request to delete, the id of
 * the creator who owns it, and the reason for deleting it. The row is kept: the service
 * marks it DELETED and stores the reason. Only the owning creator can delete a request.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DeleteRequestDTO {

    @NotBlank(message = "Request ID cannot be blank")
    private String requestId;

    @NotBlank(message = "Creator ID cannot be blank")
    private String creatorId;

    @NotBlank(message = "Deletion reason cannot be blank")
    @Size(max = 255, message = "Deletion reason must not exceed 255 characters")
    private String deletionReason;
}
