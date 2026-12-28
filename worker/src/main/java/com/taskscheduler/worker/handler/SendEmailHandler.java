package com.taskscheduler.worker.handler;

import com.fasterxml.jackson.databind.JsonNode;
import com.taskscheduler.common.model.Task;
import org.springframework.stereotype.Component;

/**
 * Simulated email-sending handler.
 */
@Component
public class SendEmailHandler extends AbstractTaskHandler {

    public static final String TYPE = "SEND_EMAIL";

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    protected void doExecute(Task task, JsonNode payload) {
        log.info("Simulated SEND_EMAIL completed for task {}", task.getId());
    }
}
