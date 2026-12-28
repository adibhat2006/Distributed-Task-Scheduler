package com.taskscheduler.common.retry;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ExponentialBackoffTest {

    @Test
    void computesExpectedDelaysInSeconds() {
        RetryPolicy policy = new ExponentialBackoff();

        assertEquals(1_000L, policy.nextDelayMs(1));
        assertEquals(2_000L, policy.nextDelayMs(2));
        assertEquals(4_000L, policy.nextDelayMs(3));
        assertEquals(8_000L, policy.nextDelayMs(4));
    }

    @Test
    void rejectsNonPositiveAttempts() {
        RetryPolicy policy = new ExponentialBackoff();
        assertThrows(IllegalArgumentException.class, () -> policy.nextDelayMs(0));
        assertThrows(IllegalArgumentException.class, () -> policy.nextDelayMs(-1));
    }
}
