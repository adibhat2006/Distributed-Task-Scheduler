package com.taskscheduler.worker.handler;

import com.taskscheduler.common.exception.TaskExecutionException;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HandlerRegistryTest {

    @Test
    void resolvesRegisteredHandlersByType() {
        HandlerRegistry registry = new HandlerRegistry(List.of(
                new SendEmailHandler(),
                new ResizeImageHandler()
        ));

        assertInstanceOf(SendEmailHandler.class, registry.getRequired(SendEmailHandler.TYPE));
        assertInstanceOf(ResizeImageHandler.class, registry.getRequired(ResizeImageHandler.TYPE));
    }

    @Test
    void throwsOnUnknownType() {
        HandlerRegistry registry = new HandlerRegistry(List.of(new SendEmailHandler()));

        assertThrows(TaskExecutionException.class, () -> registry.getRequired("UNKNOWN"));
    }

    @Test
    void rejectsDuplicateHandlerTypes() {
        assertThrows(IllegalStateException.class, () -> new HandlerRegistry(List.of(
                new SendEmailHandler(),
                new SendEmailHandler()
        )));
    }
}
