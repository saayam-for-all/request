package org.sfa.request.model.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.ZonedDateTime;

/**
 * Task token for a Step Functions state that is waiting on a person.
 * The Database team must create {@code workflow_task_token} before this
 * entity is used. The service runs with {@code ddl-auto=none}.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "workflow_task_token")
public class WorkflowTaskToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "workflow_task_token_id")
    private Long id;

    @Column(name = "request_id", nullable = false, length = 255)
    private String requestId;

    @Column(name = "purpose", nullable = false, length = 64)
    private String purpose;

    @Column(name = "task_token", nullable = false, columnDefinition = "TEXT")
    private String taskToken;

    @Column(name = "consumed", nullable = false)
    private boolean consumed;

    @Column(name = "created_at", nullable = false)
    private ZonedDateTime createdAt;
}