package com.taskscheduler.worker.loop;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.repository.TaskRepository;
import com.taskscheduler.common.retry.ExponentialBackoff;
import com.taskscheduler.common.retry.RetryPolicy;
import com.taskscheduler.worker.handler.HandlerRegistry;
import com.taskscheduler.worker.handler.TaskHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;
import redis.clients.jedis.exceptions.JedisException;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Main worker loop: moves a task ID to its processing list, claims it, executes it,
 * and marks it COMPLETED or DEAD. Handles Redis disconnects and graceful shutdown.
 */
@Component
public class WorkerLoop implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(WorkerLoop.class);

    private final String workerId = UUID.randomUUID().toString();
    private final TaskRepository taskRepository;
    private final HandlerRegistry handlerRegistry;
    private final RetryPolicy retryPolicy;
    private final Duration pollTimeout;
    private final long reconnectDelayMs;
    private final long shutdownTimeoutMs;

    private volatile boolean running = false;
    private Thread loopThread;

    public WorkerLoop(
            TaskRepository taskRepository,
            HandlerRegistry handlerRegistry,
            long pollTimeoutSeconds) {
        this(taskRepository, handlerRegistry, pollTimeoutSeconds, 1000L, 30_000L);
    }

    @Autowired
    public WorkerLoop(
            TaskRepository taskRepository,
            HandlerRegistry handlerRegistry,
            @Value("${worker.poll-timeout-seconds:2}") long pollTimeoutSeconds,
            @Value("${worker.reconnect-delay-ms:1000}") long reconnectDelayMs,
            @Value("${worker.shutdown-timeout-ms:30000}") long shutdownTimeoutMs) {
        this.taskRepository = taskRepository;
        this.handlerRegistry = handlerRegistry;
        this.retryPolicy = new ExponentialBackoff();
        this.pollTimeout = Duration.ofSeconds(Math.max(1, pollTimeoutSeconds));
        this.reconnectDelayMs = Math.max(100L, reconnectDelayMs);
        this.shutdownTimeoutMs = Math.max(1000L, shutdownTimeoutMs);
    }

    public String getWorkerId() {
        return workerId;
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        running = true;
        loopThread = new Thread(this::runLoop, "worker-loop-" + workerId.substring(0, 8));
        loopThread.start();
        log.info("Started worker loop with workerId={}", workerId);
    }

    @Override
    public void stop() {
        running = false;
        if (loopThread != null) {
            // Wait for any in-flight task to finish before interrupting.
            try {
                loopThread.join(shutdownTimeoutMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            if (loopThread.isAlive()) {
                log.warn("Worker {} did not finish within {} ms, interrupting", workerId, shutdownTimeoutMs);
                loopThread.interrupt();
            }
        }
        log.info("Stopped worker loop for workerId={}", workerId);
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void runLoop() {
        while (running && !Thread.currentThread().isInterrupted()) {
            try {
                processOne(pollTimeout);
            } catch (JedisException e) {
                if (running) {
                    log.warn("Redis connection error on workerId={}, retrying in {} ms: {}",
                            workerId, reconnectDelayMs, e.getMessage());
                    sleepQuietly(reconnectDelayMs);
                }
            } catch (Exception e) {
                if (running) {
                    log.error("Unexpected error in worker loop (workerId={})", workerId, e);
                }
            }
        }
    }

    /**
     * Polls once for a task, claims it, executes the handler, and updates its terminal status.
     *
     * @return true if a task ID was popped from the pending queue, false on poll timeout.
     */
    public boolean processOne(Duration timeout) {
        Optional<String> movedTaskId = taskRepository.blockingMoveToProcessing(workerId, timeout);
        if (movedTaskId.isEmpty()) {
            return false;
        }

        String taskId = movedTaskId.get();
        Optional<Integer> claimedAttempts = taskRepository.claim(taskId, workerId);
        if (claimedAttempts.isEmpty()) {
            return true;
        }

        int attempts = claimedAttempts.get();
        try {
            Task task = taskRepository.findById(taskId)
                    .orElseThrow(() -> new IllegalStateException("Task disappeared after claim: " + taskId));
            TaskHandler handler = handlerRegistry.getRequired(task.getType());
            handler.handle(task);
            taskRepository.complete(taskId, workerId, attempts);
        } catch (Exception ex) {
            long dueAtMs = System.currentTimeMillis() + retryPolicy.nextDelayMs(attempts);
            TaskRepository.FailOutcome outcome = taskRepository.fail(
                    taskId, workerId, attempts, ex.getMessage(), dueAtMs);
            log.warn("Task {} failed on attempt {} -> {}: {}", taskId, attempts, outcome, ex.getMessage());
        }
        return true;
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
