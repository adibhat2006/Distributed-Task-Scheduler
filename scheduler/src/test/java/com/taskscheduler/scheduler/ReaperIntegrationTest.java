package com.taskscheduler.scheduler;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.redis.RedisKeys;
import com.taskscheduler.common.repository.TaskRepository;
import com.taskscheduler.scheduler.service.DeadWorkerReaper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
@SpringBootTest
class ReaperIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("redis.host", REDIS::getHost);
        registry.add("redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private DeadWorkerReaper deadWorkerReaper;

    @Autowired
    private JedisPool jedisPool;

    @BeforeEach
    void clearRedis() {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void deadWorkerTasksAreRequeuedIncludingUnclaimedProcessingIdsAndLateResultIsIgnored() {
        String deadWorker = "dead-worker-1";
        String liveWorker = "live-worker-2";

        // Register deadWorker in workers WITHOUT an active heartbeat key (expired)
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.sadd(RedisKeys.WORKERS, deadWorker);
        }

        // Task 1: RUNNING on deadWorker (1/5 attempts)
        String runningId = UUID.randomUUID().toString();
        taskRepository.enqueue(Task.createNew(runningId, "SEND_EMAIL", "{}", 5, System.currentTimeMillis()));
        taskRepository.blockingMoveToProcessing(deadWorker, Duration.ofSeconds(1));
        int oldAttempt = taskRepository.claim(runningId, deadWorker).orElseThrow();
        assertEquals(1, oldAttempt);

        // Task 2: BLMOVEd to deadWorker's processing list, but worker crashed BEFORE claim()
        String unclaimedId = UUID.randomUUID().toString();
        taskRepository.enqueue(Task.createNew(unclaimedId, "SEND_EMAIL", "{}", 5, System.currentTimeMillis()));
        taskRepository.blockingMoveToProcessing(deadWorker, Duration.ofSeconds(1));

        deadWorkerReaper.reapDeadWorkers();

        Task requeuedRunning = taskRepository.findById(runningId).orElseThrow();
        assertEquals(TaskStatus.PENDING, requeuedRunning.getStatus());
        assertEquals("", requeuedRunning.getOwner());

        Task requeuedUnclaimed = taskRepository.findById(unclaimedId).orElseThrow();
        assertEquals(TaskStatus.PENDING, requeuedUnclaimed.getStatus());

        try (Jedis jedis = jedisPool.getResource()) {
            assertFalse(jedis.sismember(RedisKeys.WORKERS, deadWorker));
            assertFalse(jedis.exists(RedisKeys.processingQueue(deadWorker)));
        }

        // Late completion from old deadWorker is ignored (both while PENDING and after liveWorker claims it)
        assertFalse(taskRepository.complete(runningId, deadWorker, oldAttempt));

        String movedId = taskRepository.blockingMoveToProcessing(liveWorker, Duration.ofSeconds(1)).orElseThrow();
        assertEquals(runningId, movedId);
        int newAttempt = taskRepository.claim(runningId, liveWorker).orElseThrow();
        assertEquals(2, newAttempt);

        assertFalse(taskRepository.complete(runningId, deadWorker, oldAttempt));
        assertTrue(taskRepository.complete(runningId, liveWorker, newAttempt));
        assertEquals(TaskStatus.COMPLETED, taskRepository.findById(runningId).orElseThrow().getStatus());
    }

    @Test
    void deadWorkerTaskOutOfAttemptsMovesToDead() {
        String deadWorker = "dead-worker-exhausted";
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.sadd(RedisKeys.WORKERS, deadWorker);
        }

        String taskId = UUID.randomUUID().toString();
        taskRepository.enqueue(Task.createNew(taskId, "SEND_EMAIL", "{}", 1, System.currentTimeMillis()));
        taskRepository.blockingMoveToProcessing(deadWorker, Duration.ofSeconds(1));
        int attempt = taskRepository.claim(taskId, deadWorker).orElseThrow();
        assertEquals(1, attempt);

        deadWorkerReaper.reapDeadWorkers();

        Task deadTask = taskRepository.findById(taskId).orElseThrow();
        assertEquals(TaskStatus.DEAD, deadTask.getStatus());
        assertEquals(1, deadTask.getAttempts());

        try (Jedis jedis = jedisPool.getResource()) {
            assertTrue(jedis.sismember(RedisKeys.statusSet(TaskStatus.DEAD), taskId));
            assertFalse(jedis.sismember(RedisKeys.statusSet(TaskStatus.RUNNING), taskId));
            assertEquals(List.of(taskId), jedis.lrange(RedisKeys.QUEUE_DEAD, 0, -1));
            assertFalse(jedis.sismember(RedisKeys.WORKERS, deadWorker));
        }
    }
}
