package com.taskscheduler.worker;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.redis.RedisKeys;
import com.taskscheduler.common.repository.RedisTaskRepository;
import com.taskscheduler.worker.handler.HandlerRegistry;
import com.taskscheduler.worker.handler.ResizeImageHandler;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class TaskLifecycleIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @Test
    void submittedTaskMovesFromPendingToRunningToCompleted() {
        try (JedisPool pool = new JedisPool(REDIS.getHost(), REDIS.getMappedPort(6379))) {
            RedisTaskRepository repository = new RedisTaskRepository(pool);
            HandlerRegistry registry = new HandlerRegistry(List.of(
                    new SendEmailHandler(),
                    new ResizeImageHandler()
            ));
            WorkerLoop workerLoop = new WorkerLoop(repository, registry, 1);

            String taskId = UUID.randomUUID().toString();
            Task submitted = Task.createNew(
                    taskId,
                    SendEmailHandler.TYPE,
                    "{\"durationMs\":50}",
                    Task.DEFAULT_MAX_ATTEMPTS,
                    System.currentTimeMillis()
            );
            repository.enqueue(submitted);

            Task pending = repository.findById(taskId).orElseThrow();
            assertEquals(TaskStatus.PENDING, pending.getStatus());

            boolean processed = workerLoop.processOne(Duration.ofSeconds(2));
            assertTrue(processed);

            Task completed = repository.findById(taskId).orElseThrow();
            assertEquals(TaskStatus.COMPLETED, completed.getStatus());
            assertEquals(1, completed.getAttempts());
            assertEquals(workerLoop.getWorkerId(), completed.getOwner());

            try (Jedis jedis = pool.getResource()) {
                assertFalse(jedis.sismember(RedisKeys.statusSet(TaskStatus.PENDING), taskId));
                assertFalse(jedis.sismember(RedisKeys.statusSet(TaskStatus.RUNNING), taskId));
                assertTrue(jedis.sismember(RedisKeys.statusSet(TaskStatus.COMPLETED), taskId));
                assertEquals(0L, jedis.llen(RedisKeys.processingQueue(workerLoop.getWorkerId())));
            }
        }
    }
}
