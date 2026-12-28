package com.taskscheduler.worker.handler;

import com.taskscheduler.common.model.Task;

/**
 * Strategy interface for executing a specific task type.
 */
public interface TaskHandler {

    String getType();

    void handle(Task task);
}
