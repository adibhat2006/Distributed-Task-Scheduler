package com.taskscheduler.scheduler.api;

import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.repository.TaskRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.Set;

/**
 * Read-only metrics endpoint reporting task counts by status and worker counts.
 */
@RestController
public class MetricsController {

    private final TaskRepository taskRepository;

    public MetricsController(TaskRepository taskRepository) {
        this.taskRepository = taskRepository;
    }

    @GetMapping("/metrics")
    public MetricsResponse getMetrics() {
        Map<TaskStatus, Long> counts = taskRepository.countByStatus();
        long totalTasks = counts.values().stream().mapToLong(Long::longValue).sum();
        Set<String> workers = taskRepository.getKnownWorkers();
        int aliveWorkers = 0;
        for (String workerId : workers) {
            if (taskRepository.isWorkerAlive(workerId)) {
                aliveWorkers++;
            }
        }
        return new MetricsResponse(counts, totalTasks, workers.size(), aliveWorkers);
    }

    public record MetricsResponse(
            Map<TaskStatus, Long> countsByStatus,
            long totalTasks,
            int knownWorkers,
            int aliveWorkers
    ) {
    }
}
