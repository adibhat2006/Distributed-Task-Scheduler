package com.taskscheduler.scheduler;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.repository.TaskRepository;
import com.taskscheduler.scheduler.api.TaskResponse;
import com.taskscheduler.scheduler.service.DelayedTaskMover;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;

import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class RetryFlowIntegrationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7-alpine")
            .withExposedPorts(6379);

    @DynamicPropertySource
    static void redisProperties(DynamicPropertyRegistry registry) {
        registry.add("redis.host", REDIS::getHost);
        registry.add("redis.port", () -> REDIS.getMappedPort(6379));
    }

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private TaskRepository taskRepository;

    @Autowired
    private DelayedTaskMover delayedTaskMover;

    @Autowired
    private JedisPool jedisPool;

    @Test
    void retryEndpointAcceptsDeadTasksAndRejectsOthers() {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.flushAll();
        }

        ResponseEntity<String> missing = restTemplate.postForEntity("/tasks/non-existent/retry", null, String.class);
        assertEquals(HttpStatus.NOT_FOUND, missing.getStatusCode());

        String taskId = UUID.randomUUID().toString();
        Task task = Task.createNew(taskId, "SEND_EMAIL", "{}", 1, System.currentTimeMillis());
        taskRepository.enqueue(task);

        ResponseEntity<String> conflict = restTemplate.postForEntity("/tasks/" + taskId + "/retry", null, String.class);
        assertEquals(HttpStatus.CONFLICT, conflict.getStatusCode());

        taskRepository.blockingMoveToProcessing("worker-1", Duration.ofSeconds(1));
        int attempts = taskRepository.claim(taskId, "worker-1").orElseThrow();
        assertEquals(TaskRepository.FailOutcome.DEAD,
                taskRepository.fail(taskId, "worker-1", attempts, "boom", System.currentTimeMillis()));

        ResponseEntity<TaskResponse> ok = restTemplate.postForEntity("/tasks/" + taskId + "/retry", null, TaskResponse.class);
        assertEquals(HttpStatus.OK, ok.getStatusCode());
        assertNotNull(ok.getBody());
        assertEquals(TaskStatus.PENDING, ok.getBody().status());
        assertEquals(0, ok.getBody().attempts());
    }

    @Test
    void delayedMoverPromotesDueTasksToPending() {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.flushAll();
        }

        String taskId = UUID.randomUUID().toString();
        Task task = Task.createNew(taskId, "SEND_EMAIL", "{}", 5, System.currentTimeMillis());
        taskRepository.enqueue(task);
        taskRepository.blockingMoveToProcessing("worker-1", Duration.ofSeconds(1));
        int attempts = taskRepository.claim(taskId, "worker-1").orElseThrow();

        long pastDueMs = System.currentTimeMillis() - 100L;
        assertEquals(TaskRepository.FailOutcome.RETRY_WAIT,
                taskRepository.fail(taskId, "worker-1", attempts, "temporary", pastDueMs));

        delayedTaskMover.moveDueTasks();

        Task moved = taskRepository.findById(taskId).orElseThrow();
        assertEquals(TaskStatus.PENDING, moved.getStatus());
    }
}
