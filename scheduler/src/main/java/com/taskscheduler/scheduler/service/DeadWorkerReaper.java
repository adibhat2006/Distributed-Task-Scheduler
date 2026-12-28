package com.taskscheduler.scheduler.service;

import com.taskscheduler.common.repository.TaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically scans registered workers and recovers tasks from any worker whose
 * heartbeat key has expired.
 */
@Component
public class DeadWorkerReaper {

    private static final Logger log = LoggerFactory.getLogger(DeadWorkerReaper.class);

    private final TaskRepository taskRepository;

    public DeadWorkerReaper(TaskRepository taskRepository) {
        this.taskRepository = taskRepository;
    }

    @Scheduled(fixedDelay = 5000)
    public void reapDeadWorkers() {
        try {
            for (String workerId : taskRepository.getKnownWorkers()) {
                if (!taskRepository.isWorkerAlive(workerId)) {
                    int recovered = taskRepository.reapDeadWorker(workerId);
                    log.info("Reaped dead worker {} (recovered {} task(s))", workerId, recovered);
                }
            }
        } catch (Exception e) {
            log.warn("Dead-worker reaper cycle failed: {}", e.getMessage());
        }
    }
}
