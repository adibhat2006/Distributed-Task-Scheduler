package com.taskscheduler.common.exception;

/**
 * Thrown when a task handler fails while executing a task.
 */
public class TaskExecutionException extends RuntimeException {

    public TaskExecutionException(String message) {
        super(message);
    }

    public TaskExecutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
