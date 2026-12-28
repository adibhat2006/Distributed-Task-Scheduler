package com.taskscheduler.scheduler.service;

import com.taskscheduler.common.repository.TaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically moves due delayed tasks back to the pending queue.
 */
@Component
public class DelayedTaskMover {

    private static final Logger log = LoggerFactory.getLogger(DelayedTaskMover.class);
    private static final int BATCH_SIZE = 100;

    private final TaskRepository taskRepository;

    public DelayedTaskMover(TaskRepository taskRepository) {
        this.taskRepository = taskRepository;
    }

    @Scheduled(fixedDelay = 500)
    public void moveDueTasks() {
        try {
            int moved = taskRepository.moveDueDelayedTasks(System.currentTimeMillis(), BATCH_SIZE);
            if (moved > 0) {
                log.info("Moved {} due delayed task(s) to pending queue", moved);
            }
        } catch (Exception e) {
            log.warn("Failed to move delayed tasks: {}", e.getMessage());
        }
    }
}
