package org.sfa.request.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request body for deleteRequest. The frontend sends the request to delete, the id of
 * the requester who owns it, and the reason for deleting it. The request row is kept
 * and its status becomes DELETED. A request can only be deleted by its owner.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class DeleteRequestDTO {

    @NotBlank(message = "Request ID cannot be blank")
    private String requestId;

    @NotBlank(message = "Requester ID cannot be blank")
    private String requesterId;

    @NotBlank(message = "Deletion reason cannot be blank")
    @Size(max = 255, message = "Deletion reason must not exceed 255 characters")
    private String deletionReason;
}
