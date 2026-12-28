package com.taskscheduler.common.repository;

import com.taskscheduler.common.model.Task;

import java.time.Duration;
import java.util.Optional;

/**
 * Persistence and atomic queue operations for tasks.
 */
public interface TaskRepository {

    void enqueue(Task task);

    Optional<Task> findById(String id);

    /**
     * Atomically moves one task ID from the pending queue to the worker's processing list.
     */
    Optional<String> blockingMoveToProcessing(String workerId, Duration timeout);

    /**
     * Claims a task for the given worker, returning the new attempt count if claimed.
     */
    Optional<Integer> claim(String taskId, String workerId);

    /**
     * Marks a task COMPLETED if status is RUNNING and owner + attempts match.
     */
    boolean complete(String taskId, String workerId, int expectedAttempts);

    /**
     * Records an error and moves a task to DEAD if status is RUNNING and owner + attempts match.
     */
    boolean moveToDead(String taskId, String workerId, int expectedAttempts, String errorMessage);
}
