package com.taskscheduler.worker;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.redis.RedisKeys;
import com.taskscheduler.common.repository.RedisTaskRepository;
import com.taskscheduler.worker.handler.HandlerRegistry;
import com.taskscheduler.worker.handler.TaskHandler;
import com.taskscheduler.worker.loop.WorkerLoop;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Duration;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class MultiWorkerIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @Test
    void threeWorkersProcess100TasksWithSingleExecutionEach() throws InterruptedException {
        try (JedisPool pool = new JedisPool(REDIS.getHost(), REDIS.getMappedPort(6379))) {
            try (Jedis jedis = pool.getResource()) {
                jedis.flushAll();
            }

            RedisTaskRepository repository = new RedisTaskRepository(pool);
            Map<String, AtomicInteger> executions = new ConcurrentHashMap<>();

            TaskHandler countingHandler = new TaskHandler() {
                @Override
                public String getType() {
                    return "COUNT_TASK";
                }

                @Override
                public void handle(Task task) {
                    executions.computeIfAbsent(task.getId(), k -> new AtomicInteger()).incrementAndGet();
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            };

            HandlerRegistry registry = new HandlerRegistry(List.of(countingHandler));
            List<WorkerLoop> workers = List.of(
                    new WorkerLoop(repository, registry, 1),
                    new WorkerLoop(repository, registry, 1),
                    new WorkerLoop(repository, registry, 1)
            );

            int totalTasks = 100;
            for (int i = 0; i < totalTasks; i++) {
                Task task = Task.createNew(
                        "task-" + i + "-" + UUID.randomUUID(),
                        "COUNT_TASK",
                        "{}",
                        Task.DEFAULT_MAX_ATTEMPTS,
                        System.currentTimeMillis()
                );
                repository.enqueue(task);
            }

            workers.forEach(WorkerLoop::start);
            try {
                long deadline = System.currentTimeMillis() + 30_000L;
                long completed = 0;
                while (System.currentTimeMillis() < deadline) {
                    try (Jedis jedis = pool.getResource()) {
                        completed = jedis.scard(RedisKeys.statusSet(TaskStatus.COMPLETED));
                    }
                    if (completed == totalTasks) {
                        break;
                    }
                    Thread.sleep(100);
                }
                assertEquals(totalTasks, completed, "All 100 tasks should complete");
            } finally {
                workers.forEach(WorkerLoop::stop);
            }

            assertEquals(totalTasks, executions.size());
            executions.forEach((id, count) ->
                    assertEquals(1, count.get(), "Task " + id + " must execute exactly once"));

            Set<String> owners = new HashSet<>();
            try (Jedis jedis = pool.getResource()) {
                for (String taskId : executions.keySet()) {
                    Task task = repository.findById(taskId).orElseThrow();
                    assertEquals(TaskStatus.COMPLETED, task.getStatus());
                    owners.add(task.getOwner());
                }
            }
            assertTrue(owners.size() > 1, "Work should be spread across multiple workers");
        }
    }

    @Test
    void completionWithWrongOwnerOrAttemptIsRejected() {
        try (JedisPool pool = new JedisPool(REDIS.getHost(), REDIS.getMappedPort(6379))) {
            try (Jedis jedis = pool.getResource()) {
                jedis.flushAll();
            }

            RedisTaskRepository repository = new RedisTaskRepository(pool);
            String taskId = UUID.randomUUID().toString();
            Task task = Task.createNew(taskId, "SEND_EMAIL", "{}", Task.DEFAULT_MAX_ATTEMPTS, System.currentTimeMillis());
            repository.enqueue(task);

            String moved = repository.blockingMoveToProcessing("worker-a", Duration.ofSeconds(1)).orElseThrow();
            assertEquals(taskId, moved);

            int attempt = repository.claim(taskId, "worker-a").orElseThrow();
            assertEquals(1, attempt);

            assertFalse(repository.complete(taskId, "worker-b", 1));
            assertFalse(repository.complete(taskId, "worker-a", 2));

            Task stillRunning = repository.findById(taskId).orElseThrow();
            assertEquals(TaskStatus.RUNNING, stillRunning.getStatus());
            assertEquals("worker-a", stillRunning.getOwner());
            assertEquals(1, stillRunning.getAttempts());

            assertTrue(repository.complete(taskId, "worker-a", 1));
            Task completed = repository.findById(taskId).orElseThrow();
            assertEquals(TaskStatus.COMPLETED, completed.getStatus());
        }
    }
}
