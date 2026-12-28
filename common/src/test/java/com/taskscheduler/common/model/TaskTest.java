package com.taskscheduler.common.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TaskTest {

    @Test
    void createNewStartsInPendingWithZeroAttempts() {
        Task task = Task.createNew("task-1", "SEND_EMAIL", "{\"durationMs\":50}", 5, 1000L);

        assertEquals("task-1", task.getId());
        assertEquals("SEND_EMAIL", task.getType());
        assertEquals(TaskStatus.PENDING, task.getStatus());
        assertEquals(0, task.getAttempts());
        assertEquals(5, task.getMaxAttempts());
        assertEquals("", task.getOwner());
    }

    @Test
    void controlledTransitionsFollowLifecycle() {
        Task task = Task.createNew("task-1", "SEND_EMAIL", "{}", 5, 1000L);

        task.markRunning("worker-a", 2000L);
        assertEquals(TaskStatus.RUNNING, task.getStatus());
        assertEquals(1, task.getAttempts());
        assertEquals("worker-a", task.getOwner());

        task.markCompleted("worker-a", 1, 3000L);
        assertEquals(TaskStatus.COMPLETED, task.getStatus());
        assertEquals(3000L, task.getUpdatedAt());
    }

    @Test
    void completeRejectsWrongOwnerOrAttempt() {
        Task task = Task.createNew("task-1", "SEND_EMAIL", "{}", 5, 1000L);
        task.markRunning("worker-a", 2000L);

        assertThrows(IllegalStateException.class, () -> task.markCompleted("worker-b", 1, 3000L));
        assertThrows(IllegalStateException.class, () -> task.markCompleted("worker-a", 2, 3000L));
    }

    @Test
    void markRunningRejectsCompletedTask() {
        Task task = Task.createNew("task-1", "SEND_EMAIL", "{}", 5, 1000L);
        task.markRunning("worker-a", 2000L);
        task.markCompleted("worker-a", 1, 3000L);

        assertThrows(IllegalStateException.class, () -> task.markRunning("worker-b", 4000L));
    }
}
