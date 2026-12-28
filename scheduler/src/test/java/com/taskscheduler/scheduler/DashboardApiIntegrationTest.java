package com.taskscheduler.scheduler;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.repository.TaskRepository;
import com.taskscheduler.scheduler.api.MetricsController;
import com.taskscheduler.scheduler.api.TaskController;
import org.junit.jupiter.api.BeforeEach;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class DashboardApiIntegrationTest {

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
    private JedisPool jedisPool;

    @BeforeEach
    void clearRedis() {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.flushAll();
        }
    }

    @Test
    void metricsTasksPaginationWorkersAndDashboardWork() {
        taskRepository.enqueue(Task.createNew(UUID.randomUUID().toString(), "SEND_EMAIL", "{}", 5, 1000L));
        taskRepository.enqueue(Task.createNew(UUID.randomUUID().toString(), "RESIZE_IMAGE", "{}", 5, 2000L));
        taskRepository.sendHeartbeat("worker-live-1", 15);

        ResponseEntity<MetricsController.MetricsResponse> metrics =
                restTemplate.getForEntity("/metrics", MetricsController.MetricsResponse.class);
        assertEquals(HttpStatus.OK, metrics.getStatusCode());
        assertNotNull(metrics.getBody());
        assertEquals(2L, metrics.getBody().totalTasks());
        assertEquals(2L, metrics.getBody().countsByStatus().get(TaskStatus.PENDING));
        assertEquals(1, metrics.getBody().aliveWorkers());

        ResponseEntity<TaskController.TaskPageResponse> page =
                restTemplate.getForEntity("/tasks?status=PENDING&page=0&size=1", TaskController.TaskPageResponse.class);
        assertEquals(HttpStatus.OK, page.getStatusCode());
        assertNotNull(page.getBody());
        assertEquals(1, page.getBody().items().size());
        assertEquals(2L, page.getBody().total());

        ResponseEntity<List> workers = restTemplate.getForEntity("/workers", List.class);
        assertEquals(HttpStatus.OK, workers.getStatusCode());
        assertNotNull(workers.getBody());
        assertEquals(1, workers.getBody().size());
        @SuppressWarnings("unchecked")
        Map<String, Object> worker = (Map<String, Object>) workers.getBody().get(0);
        assertEquals("worker-live-1", worker.get("workerId"));
        assertEquals(true, worker.get("alive"));

        ResponseEntity<String> invalidStatus = restTemplate.getForEntity("/tasks?status=BOGUS", String.class);
        assertEquals(HttpStatus.BAD_REQUEST, invalidStatus.getStatusCode());

        ResponseEntity<String> html = restTemplate.getForEntity("/", String.class);
        assertEquals(HttpStatus.OK, html.getStatusCode());
        assertNotNull(html.getBody());
        assertTrue(html.getBody().contains("Distributed Task Scheduler"));
    }
}
