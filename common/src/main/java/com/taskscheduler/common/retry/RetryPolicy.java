package com.taskscheduler.common.retry;

/**
 * Computes the delay before retrying a failed task.
 */
public interface RetryPolicy {

    long nextDelayMs(int attempts);
}
