package com.taskscheduler.worker.heartbeat;

import com.taskscheduler.common.repository.TaskRepository;
import com.taskscheduler.worker.loop.WorkerLoop;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.SmartLifecycle;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Dedicated heartbeat thread that refreshes the worker's TTL key in Redis every 5s
 * independently of task execution.
 */
@Component
public class WorkerHeartbeat implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(WorkerHeartbeat.class);

    private final TaskRepository taskRepository;
    private final String workerId;
    private final long intervalMs;
    private final int ttlSeconds;

    private volatile boolean running = false;
    private ScheduledExecutorService scheduler;

    public WorkerHeartbeat(
            TaskRepository taskRepository,
            WorkerLoop workerLoop,
            @Value("${worker.heartbeat-interval-ms:5000}") long intervalMs,
            @Value("${worker.heartbeat-ttl-seconds:15}") int ttlSeconds) {
        this.taskRepository = taskRepository;
        this.workerId = workerLoop.getWorkerId();
        this.intervalMs = Math.max(500L, intervalMs);
        this.ttlSeconds = Math.max(2, ttlSeconds);
    }

    @Override
    public void start() {
        if (running) {
            return;
        }
        running = true;
        sendBeat();
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "worker-heartbeat-" + workerId.substring(0, 8));
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::sendBeat, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
        log.info("Started heartbeat for workerId={} (interval={}ms, ttl={}s)", workerId, intervalMs, ttlSeconds);
    }

    @Override
    public void stop() {
        running = false;
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        log.info("Stopped heartbeat for workerId={}", workerId);
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void sendBeat() {
        if (!running) {
            return;
        }
        try {
            taskRepository.sendHeartbeat(workerId, ttlSeconds);
        } catch (Exception e) {
            log.warn("Heartbeat failed for workerId={}: {}", workerId, e.getMessage());
        }
    }
}
