package com.taskscheduler.worker.handler;

import com.taskscheduler.common.exception.TaskExecutionException;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Looks up {@link TaskHandler} implementations by task type without switch statements.
 */
@Component
public class HandlerRegistry {

    private final Map<String, TaskHandler> handlersByType;

    public HandlerRegistry(List<TaskHandler> handlers) {
        Map<String, TaskHandler> map = new HashMap<>();
        for (TaskHandler handler : handlers) {
            TaskHandler existing = map.put(handler.getType(), handler);
            if (existing != null) {
                throw new IllegalStateException("Duplicate handler registered for type: " + handler.getType());
            }
        }
        this.handlersByType = Map.copyOf(map);
    }

    public TaskHandler getRequired(String type) {
        TaskHandler handler = handlersByType.get(type);
        if (handler == null) {
            throw new TaskExecutionException("No handler registered for task type: " + type);
        }
        return handler;
    }
}
