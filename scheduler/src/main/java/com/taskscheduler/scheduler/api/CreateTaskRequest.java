package com.taskscheduler.scheduler.api;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Request body for submitting a new background task.
 */
public record CreateTaskRequest(
        String type,
        JsonNode payload,
        Integer maxAttempts
) {
}
