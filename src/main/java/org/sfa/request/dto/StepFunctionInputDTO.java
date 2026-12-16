package org.sfa.request.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/** Input of the matching workflow. Its steps read everything else from the database. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StepFunctionInputDTO {

    private String requestId;
}
