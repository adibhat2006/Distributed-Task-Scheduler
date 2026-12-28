package com.taskscheduler.common.retry;

/**
 * Exponential backoff policy: 2^(attempts - 1) seconds (1s, 2s, 4s, 8s, ...).
 */
public class ExponentialBackoff implements RetryPolicy {

    @Override
    public long nextDelayMs(int attempts) {
        if (attempts < 1) {
            throw new IllegalArgumentException("attempts must be >= 1");
        }
        int exponent = Math.min(attempts - 1, 30);
        return (1L << exponent) * 1000L;
    }
}
