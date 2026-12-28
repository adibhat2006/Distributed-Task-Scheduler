package com.taskscheduler.common.redis;

import com.taskscheduler.common.model.TaskStatus;

/**
 * Single source of truth for all Redis key names and key builders.
 */
public final class RedisKeys {

    public static final String QUEUE_PENDING = "queue:pending";
    public static final String QUEUE_DELAYED = "queue:delayed";
    public static final String QUEUE_DEAD = "queue:dead";
    public static final String WORKERS = "workers";

    private RedisKeys() {
    }

    public static String task(String id) {
        return "task:" + id;
    }

    public static String processingQueue(String workerId) {
        return "queue:processing:" + workerId;
    }

    public static String workerHeartbeat(String workerId) {
        return "worker:" + workerId;
    }

    public static String statusSet(TaskStatus status) {
        return "tasks:status:" + status.name();
    }
}
