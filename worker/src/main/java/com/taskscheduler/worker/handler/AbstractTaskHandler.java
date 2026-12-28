package com.taskscheduler.worker.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.taskscheduler.common.exception.TaskExecutionException;
import com.taskscheduler.common.model.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Base handler providing JSON payload parsing, simulated work duration, and logging.
 */
public abstract class AbstractTaskHandler implements TaskHandler {

    private static final long DEFAULT_DURATION_MS = 100L;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    protected final Logger log = LoggerFactory.getLogger(getClass());

    @Override
    public final void handle(Task task) {
        JsonNode payload = parsePayload(task.getPayload());
        long durationMs = payload.hasNonNull("durationMs") ? payload.get("durationMs").asLong(DEFAULT_DURATION_MS) : DEFAULT_DURATION_MS;
        if (durationMs < 0) {
            throw new TaskExecutionException("durationMs must be >= 0");
        }

        log.info("Executing task {} (type={}, attempt={}/{}, durationMs={})",
                task.getId(), task.getType(), task.getAttempts(), task.getMaxAttempts(), durationMs);

        if (durationMs > 0) {
            try {
                Thread.sleep(durationMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new TaskExecutionException("Task execution interrupted", e);
            }
        }

        doExecute(task, payload);
        log.info("Finished task {} (type={})", task.getId(), task.getType());
    }

    protected abstract void doExecute(Task task, JsonNode payload);

    private static JsonNode parsePayload(String rawPayload) {
        try {
            return MAPPER.readTree(rawPayload == null || rawPayload.isBlank() ? "{}" : rawPayload);
        } catch (Exception e) {
            throw new TaskExecutionException("Invalid JSON payload", e);
        }
    }
}
