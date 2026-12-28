package com.taskscheduler.common.model;

/**
 * Lifecycle states of a task in the distributed scheduler.
 */
public enum TaskStatus {
    PENDING,
    RUNNING,
    RETRY_WAIT,
    COMPLETED,
    DEAD
}
