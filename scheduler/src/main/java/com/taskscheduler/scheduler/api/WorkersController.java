package com.taskscheduler.scheduler.api;

import com.taskscheduler.common.repository.TaskRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Comparator;
import java.util.List;

/**
 * Read-only endpoint listing registered workers, liveness, and active processing tasks.
 */
@RestController
public class WorkersController {

    private final TaskRepository taskRepository;

    public WorkersController(TaskRepository taskRepository) {
        this.taskRepository = taskRepository;
    }

    @GetMapping("/workers")
    public List<WorkerInfoResponse> getWorkers() {
        return taskRepository.getKnownWorkers().stream()
                .sorted(Comparator.naturalOrder())
                .map(workerId -> new WorkerInfoResponse(
                        workerId,
                        taskRepository.isWorkerAlive(workerId),
                        taskRepository.getWorkerProcessingTasks(workerId)
                ))
                .toList();
    }

    public record WorkerInfoResponse(
            String workerId,
            boolean alive,
            List<String> currentTasks
    ) {
    }
}
