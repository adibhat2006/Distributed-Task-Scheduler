package com.taskscheduler.common.repository;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Persistence and atomic queue operations for tasks.
 */
public interface TaskRepository {

    enum FailOutcome {
        RETRY_WAIT,
        DEAD,
        REJECTED
    }

    enum RetryOutcome {
        QUEUED,
        NOT_FOUND,
        NOT_DEAD
    }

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
     * Handles a task failure: schedules RETRY_WAIT in delayed queue or moves to DEAD at maxAttempts.
     */
    FailOutcome fail(String taskId, String workerId, int expectedAttempts, String errorMessage, long dueAtMs);

    /**
     * Atomically moves due tasks from queue:delayed to queue:pending.
     */
    int moveDueDelayedTasks(long nowMs, int batchSize);

    /**
     * Resets a DEAD task's attempts and moves it back to PENDING.
     */
    RetryOutcome retryDeadTask(String taskId);

    /**
     * Refreshes the worker's heartbeat key with TTL and ensures its ID is in the workers set.
     */
    void sendHeartbeat(String workerId, int ttlSeconds);

    /**
     * Returns all known worker IDs from the workers set.
     */
    Set<String> getKnownWorkers();

    /**
     * Checks whether a worker's heartbeat key currently exists.
     */
    boolean isWorkerAlive(String workerId);

    /**
     * Atomically recovers tasks from a dead worker's processing list and removes it from workers.
     */
    int reapDeadWorker(String workerId);

    /**
     * Returns task counts grouped by {@link TaskStatus}.
     */
    Map<TaskStatus, Long> countByStatus();

    /**
     * Returns a paginated list of tasks (optionally filtered by status), sorted newest first.
     */
    List<Task> findTasks(TaskStatus status, int page, int size);

    /**
     * Returns total number of tasks matching the optional status filter.
     */
    long countTasks(TaskStatus status);

    /**
     * Returns task IDs currently in a worker's processing list.
     */
    List<String> getWorkerProcessingTasks(String workerId);
}
