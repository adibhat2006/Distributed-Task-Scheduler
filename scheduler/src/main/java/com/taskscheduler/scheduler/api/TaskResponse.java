package com.taskscheduler.scheduler.api;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;

/**
 * API representation of a task returned by the scheduler.
 */
public record TaskResponse(
        String id,
        String type,
        String payload,
        TaskStatus status,
        int attempts,
        int maxAttempts,
        String owner,
        String error,
        long createdAt,
        long updatedAt
) {
    public static TaskResponse from(Task task) {
        return new TaskResponse(
                task.getId(),
                task.getType(),
                task.getPayload(),
                task.getStatus(),
                task.getAttempts(),
                task.getMaxAttempts(),
                task.getOwner(),
                task.getError(),
                task.getCreatedAt(),
                task.getUpdatedAt()
        );
    }
}
