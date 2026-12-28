package com.taskscheduler.worker;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.redis.RedisKeys;
import com.taskscheduler.common.repository.RedisTaskRepository;
import com.taskscheduler.common.repository.TaskRepository;
import com.taskscheduler.worker.handler.HandlerRegistry;
import com.taskscheduler.worker.handler.SendEmailHandler;
import com.taskscheduler.worker.loop.WorkerLoop;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class RetryAndDeadLetterIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @Test
    void failingTaskRetriesWithBackoffAndLandsInDeadAfterFiveAttempts() {
        try (JedisPool pool = new JedisPool(REDIS.getHost(), REDIS.getMappedPort(6379))) {
            try (Jedis jedis = pool.getResource()) {
                jedis.flushAll();
            }

            RedisTaskRepository repository = new RedisTaskRepository(pool);
            HandlerRegistry registry = new HandlerRegistry(List.of(new SendEmailHandler()));
            WorkerLoop worker = new WorkerLoop(repository, registry, 1);

            String taskId = UUID.randomUUID().toString();
            Task task = Task.createNew(
                    taskId,
                    SendEmailHandler.TYPE,
                    "{\"durationMs\":10,\"failRate\":1.0}",
                    Task.DEFAULT_MAX_ATTEMPTS,
                    System.currentTimeMillis()
            );
            repository.enqueue(task);

            long[] expectedDelaysMs = {1_000L, 2_000L, 4_000L, 8_000L};
            for (int attempt = 1; attempt <= 4; attempt++) {
                long beforeMs = System.currentTimeMillis();
                assertTrue(worker.processOne(Duration.ofSeconds(1)));

                Task retryWait = repository.findById(taskId).orElseThrow();
                assertEquals(TaskStatus.RETRY_WAIT, retryWait.getStatus());
                assertEquals(attempt, retryWait.getAttempts());

                Double dueScore;
                try (Jedis jedis = pool.getResource()) {
                    dueScore = jedis.zscore(RedisKeys.QUEUE_DELAYED, taskId);
                }
                assertNotNull(dueScore);
                long delayMs = dueScore.longValue() - beforeMs;
                assertTrue(delayMs >= expectedDelaysMs[attempt - 1] - 500
                                && delayMs <= expectedDelaysMs[attempt - 1] + 2000,
                        "Expected delay around " + expectedDelaysMs[attempt - 1] + " ms, got " + delayMs);

                int moved = repository.moveDueDelayedTasks(dueScore.longValue() + 1L, 100);
                assertEquals(1, moved);
            }

            // 5th and final attempt -> DEAD
            assertTrue(worker.processOne(Duration.ofSeconds(1)));
            Task dead = repository.findById(taskId).orElseThrow();
            assertEquals(TaskStatus.DEAD, dead.getStatus());
            assertEquals(5, dead.getAttempts());
            assertTrue(dead.getError().contains("Simulated failure"));

            try (Jedis jedis = pool.getResource()) {
                assertTrue(jedis.sismember(RedisKeys.statusSet(TaskStatus.DEAD), taskId));
                assertFalse(jedis.sismember(RedisKeys.statusSet(TaskStatus.RETRY_WAIT), taskId));
                assertEquals(List.of(taskId), jedis.lrange(RedisKeys.QUEUE_DEAD, 0, -1));
                assertNull(jedis.zscore(RedisKeys.QUEUE_DELAYED, taskId));
            }

            // Manual retry on DEAD resets attempts and re-queues as PENDING
            assertEquals(TaskRepository.RetryOutcome.QUEUED, repository.retryDeadTask(taskId));
            Task retried = repository.findById(taskId).orElseThrow();
            assertEquals(TaskStatus.PENDING, retried.getStatus());
            assertEquals(0, retried.getAttempts());
            assertEquals("", retried.getError());

            assertEquals(TaskRepository.RetryOutcome.NOT_DEAD, repository.retryDeadTask(taskId));
            assertEquals(TaskRepository.RetryOutcome.NOT_FOUND, repository.retryDeadTask("missing-id"));
        }
    }
}
