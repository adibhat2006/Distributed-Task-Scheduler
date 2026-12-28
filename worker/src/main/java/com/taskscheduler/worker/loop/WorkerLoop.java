package com.taskscheduler.worker.loop;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.repository.TaskRepository;
import com.taskscheduler.worker.handler.HandlerRegistry;
import com.taskscheduler.worker.handler.TaskHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Main worker loop: moves a task ID to its processing list, claims it, executes it,
 * and marks it COMPLETED or DEAD.
 */
@Component
public class WorkerLoop implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(WorkerLoop.class);

    private final String workerId = UUID.randomUUID().toString();
    private final TaskRepository taskRepository;
    private final HandlerRegistry handlerRegistry;
    private final Duration pollTimeout;

    private volatile boolean running = false;
    private Thread loopThread;

    public WorkerLoop(
            TaskRepository taskRepository,
            HandlerRegistry handlerRegistry,
            @Value("${worker.poll-timeout-seconds:2}") long pollTimeoutSeconds) {
        this.taskRepository = taskRepository;
        this.handlerRegistry = handlerRegistry;
        this.pollTimeout = Duration.ofSeconds(Math.max(1, pollTimeoutSeconds));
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
            loopThread.interrupt();
            try {
                loopThread.join(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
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
            log.warn("Task {} failed on attempt {}: {}", taskId, attempts, ex.getMessage());
            taskRepository.moveToDead(taskId, workerId, attempts, ex.getMessage());
        }
        return true;
    }
}
