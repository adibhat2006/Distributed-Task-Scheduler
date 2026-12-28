package com.taskscheduler.common.model;

import java.util.Map;
import java.util.Objects;

/**
 * Domain entity representing a background task with controlled state transitions.
 */
public class Task {

    public static final int DEFAULT_MAX_ATTEMPTS = 5;

    private final String id;
    private final String type;
    private final String payload;
    private TaskStatus status;
    private int attempts;
    private final int maxAttempts;
    private String owner;
    private String error;
    private final long createdAt;
    private long updatedAt;

    private Task(
            String id,
            String type,
            String payload,
            TaskStatus status,
            int attempts,
            int maxAttempts,
            String owner,
            String error,
            long createdAt,
            long updatedAt) {
        this.id = requireNonBlank(id, "id");
        this.type = requireNonBlank(type, "type");
        this.payload = Objects.requireNonNull(payload, "payload must not be null");
        this.status = Objects.requireNonNull(status, "status must not be null");
        if (attempts < 0) {
            throw new IllegalArgumentException("attempts must be >= 0");
        }
        if (maxAttempts < 1) {
            throw new IllegalArgumentException("maxAttempts must be >= 1");
        }
        this.attempts = attempts;
        this.maxAttempts = maxAttempts;
        this.owner = owner == null ? "" : owner;
        this.error = error == null ? "" : error;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static Task createNew(String id, String type, String payload, int maxAttempts, long nowMs) {
        return new Task(id, type, payload, TaskStatus.PENDING, 0, maxAttempts, "", "", nowMs, nowMs);
    }

    public static Task fromHash(Map<String, String> fields) {
        if (fields == null || fields.isEmpty()) {
            throw new IllegalArgumentException("Task hash fields must not be empty");
        }
        return new Task(
                fields.get("id"),
                fields.get("type"),
                fields.getOrDefault("payload", "{}"),
                TaskStatus.valueOf(fields.get("status")),
                Integer.parseInt(fields.getOrDefault("attempts", "0")),
                Integer.parseInt(fields.getOrDefault("maxAttempts", String.valueOf(DEFAULT_MAX_ATTEMPTS))),
                fields.getOrDefault("owner", ""),
                fields.getOrDefault("error", ""),
                Long.parseLong(fields.get("createdAt")),
                Long.parseLong(fields.get("updatedAt"))
        );
    }

    /**
     * Transitions the task from PENDING to RUNNING, assigning the owning worker and incrementing attempts.
     */
    public void markRunning(String workerId, long nowMs) {
        if (status != TaskStatus.PENDING && status != TaskStatus.RETRY_WAIT) {
            throw new IllegalStateException("Cannot mark RUNNING from status " + status);
        }
        this.owner = requireNonBlank(workerId, "workerId");
        this.attempts += 1;
        this.status = TaskStatus.RUNNING;
        this.updatedAt = nowMs;
    }

    /**
     * Transitions the task to COMPLETED only if the caller owns the current attempt.
     */
    public void markCompleted(String workerId, int expectedAttempts, long nowMs) {
        verifyOwnership(workerId, expectedAttempts);
        this.status = TaskStatus.COMPLETED;
        this.error = "";
        this.updatedAt = nowMs;
    }

    /**
     * Transitions the task to DEAD only if the caller owns the current attempt.
     */
    public void markDead(String workerId, int expectedAttempts, String errorMessage, long nowMs) {
        verifyOwnership(workerId, expectedAttempts);
        this.status = TaskStatus.DEAD;
        this.error = errorMessage == null ? "" : errorMessage;
        this.updatedAt = nowMs;
    }

    private void verifyOwnership(String workerId, int expectedAttempts) {
        if (status != TaskStatus.RUNNING) {
            throw new IllegalStateException("Task is not RUNNING (current=" + status + ")");
        }
        if (!Objects.equals(this.owner, workerId)) {
            throw new IllegalStateException("Owner mismatch: expected " + this.owner + ", got " + workerId);
        }
        if (this.attempts != expectedAttempts) {
            throw new IllegalStateException("Attempts mismatch: expected " + this.attempts + ", got " + expectedAttempts);
        }
    }

    private static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        return value;
    }

    public String getId() {
        return id;
    }

    public String getType() {
        return type;
    }

    public String getPayload() {
        return payload;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public String getOwner() {
        return owner;
    }

    public String getError() {
        return error;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public long getUpdatedAt() {
        return updatedAt;
    }
}
