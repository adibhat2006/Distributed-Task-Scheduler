package com.taskscheduler.worker.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskscheduler.common.model.Task;
import org.springframework.stereotype.Component;

/**
 * Simulated image-resizing handler.
 */
@Component
public class ResizeImageHandler extends AbstractTaskHandler {

    public static final String TYPE = "RESIZE_IMAGE";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    protected void doExecute(Task task, JsonNode payload) {
        log.info("Simulated RESIZE_IMAGE completed for task {}", task.getId());
    }
}
