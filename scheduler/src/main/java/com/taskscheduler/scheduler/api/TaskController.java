package com.taskscheduler.scheduler.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.repository.TaskRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * REST endpoints for submitting and inspecting background tasks.
 */
@RestController
@RequestMapping("/tasks")
public class TaskController {

    private static final int MAX_PAYLOAD_BYTES = 65_536;
    private static final Pattern TYPE_PATTERN = Pattern.compile("^[a-zA-Z0-9_-]{1,64}$");

    private final TaskRepository taskRepository;
    private final ObjectMapper objectMapper;

    public TaskController(TaskRepository taskRepository, ObjectMapper objectMapper) {
        this.taskRepository = taskRepository;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<TaskResponse> createTask(@RequestBody CreateTaskRequest request) {
        if (request == null || request.type() == null || !TYPE_PATTERN.matcher(request.type()).matches()) {
            throw new IllegalArgumentException("type must match ^[a-zA-Z0-9_-]{1,64}$");
        }
        if (request.payload() == null || request.payload().isNull()) {
            throw new IllegalArgumentException("payload must not be null");
        }

        String payloadJson;
        try {
            payloadJson = objectMapper.writeValueAsString(request.payload());
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("payload must be valid JSON", e);
        }

        if (payloadJson.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            throw new IllegalArgumentException("payload exceeds maximum size of " + MAX_PAYLOAD_BYTES + " bytes");
        }

        int maxAttempts = request.maxAttempts() != null ? request.maxAttempts() : Task.DEFAULT_MAX_ATTEMPTS;
        if (maxAttempts < 1 || maxAttempts > 20) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 20");
        }

        long nowMs = System.currentTimeMillis();
        Task task = Task.createNew(UUID.randomUUID().toString(), request.type(), payloadJson, maxAttempts, nowMs);
        taskRepository.enqueue(task);
        return ResponseEntity.status(HttpStatus.CREATED).body(TaskResponse.from(task));
    }

    @GetMapping
    public TaskPageResponse listTasks(
            @RequestParam(name = "status", required = false) String statusParam,
            @RequestParam(name = "page", defaultValue = "0") int page,
            @RequestParam(name = "size", defaultValue = "20") int size) {
        if (page < 0) {
            throw new IllegalArgumentException("page must be >= 0");
        }
        if (size < 1 || size > 100) {
            throw new IllegalArgumentException("size must be between 1 and 100");
        }
        TaskStatus status = parseOptionalStatus(statusParam);
        List<TaskResponse> items = taskRepository.findTasks(status, page, size)
                .stream()
                .map(TaskResponse::from)
                .toList();
        long total = taskRepository.countTasks(status);
        return new TaskPageResponse(items, page, size, total);
    }

    @GetMapping("/{id}")
    public ResponseEntity<TaskResponse> getTask(@PathVariable("id") String id) {
        return taskRepository.findById(id)
                .map(TaskResponse::from)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static TaskStatus parseOptionalStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return TaskStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid status: " + raw);
        }
    }

    public record TaskPageResponse(List<TaskResponse> items, int page, int size, long total) {
    }

    @PostMapping("/{id}/retry")
    public ResponseEntity<TaskResponse> retryDeadTask(@PathVariable("id") String id) {
        TaskRepository.RetryOutcome outcome = taskRepository.retryDeadTask(id);
        return switch (outcome) {
            case NOT_FOUND -> ResponseEntity.notFound().build();
            case NOT_DEAD -> throw new IllegalStateException("Only DEAD tasks can be retried");
            case QUEUED -> taskRepository.findById(id)
                    .map(TaskResponse::from)
                    .map(ResponseEntity::ok)
                    .orElseGet(() -> ResponseEntity.notFound().build());
        };
    }
}
