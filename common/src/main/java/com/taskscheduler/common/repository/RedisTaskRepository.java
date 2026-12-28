package com.taskscheduler.common.repository;

import com.taskscheduler.common.model.Task;
import com.taskscheduler.common.model.TaskStatus;
import com.taskscheduler.common.redis.RedisKeys;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.args.ListDirection;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Jedis-backed implementation of {@link TaskRepository} using Lua scripts for atomic transitions.
 */
public class RedisTaskRepository implements TaskRepository {

    private static final Logger log = LoggerFactory.getLogger(RedisTaskRepository.class);

    private final JedisPool jedisPool;
    private final String enqueueScript;
    private final String claimScript;
    private final String completeScript;
    private final String failScript;
    private final String moveDueDelayedScript;
    private final String retryDeadScript;
    private final String reapWorkerScript;

    public RedisTaskRepository(JedisPool jedisPool) {
        this.jedisPool = jedisPool;
        this.enqueueScript = loadScript("/lua/enqueue.lua");
        this.claimScript = loadScript("/lua/claim.lua");
        this.completeScript = loadScript("/lua/complete.lua");
        this.failScript = loadScript("/lua/fail.lua");
        this.moveDueDelayedScript = loadScript("/lua/move_due_delayed.lua");
        this.retryDeadScript = loadScript("/lua/retry_dead.lua");
        this.reapWorkerScript = loadScript("/lua/reap_worker.lua");
    }

    @Override
    public void enqueue(Task task) {
        List<String> keys = List.of(
                RedisKeys.task(task.getId()),
                RedisKeys.statusSet(TaskStatus.PENDING),
                RedisKeys.QUEUE_PENDING
        );
        List<String> args = List.of(
                task.getId(),
                task.getType(),
                task.getPayload(),
                task.getStatus().name(),
                String.valueOf(task.getAttempts()),
                String.valueOf(task.getMaxAttempts()),
                task.getOwner(),
                task.getError(),
                String.valueOf(task.getCreatedAt()),
                String.valueOf(task.getUpdatedAt())
        );
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.eval(enqueueScript, keys, args);
        }
    }

    @Override
    public Optional<Task> findById(String id) {
        try (Jedis jedis = jedisPool.getResource()) {
            Map<String, String> fields = jedis.hgetAll(RedisKeys.task(id));
            if (fields == null || fields.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(Task.fromHash(fields));
        }
    }

    @Override
    public Optional<String> blockingMoveToProcessing(String workerId, Duration timeout) {
        double timeoutSeconds = Math.max(1.0, timeout.toMillis() / 1000.0);
        try (Jedis jedis = jedisPool.getResource()) {
            String taskId = jedis.blmove(
                    RedisKeys.QUEUE_PENDING,
                    RedisKeys.processingQueue(workerId),
                    ListDirection.LEFT,
                    ListDirection.RIGHT,
                    timeoutSeconds
            );
            return Optional.ofNullable(taskId);
        }
    }

    @Override
    public Optional<Integer> claim(String taskId, String workerId) {
        List<String> keys = List.of(
                RedisKeys.task(taskId),
                RedisKeys.statusSet(TaskStatus.PENDING),
                RedisKeys.statusSet(TaskStatus.RUNNING)
        );
        List<String> args = List.of(
                taskId,
                workerId,
                String.valueOf(System.currentTimeMillis())
        );
        try (Jedis jedis = jedisPool.getResource()) {
            Object result = jedis.eval(claimScript, keys, args);
            long attempts = ((Number) result).longValue();
            if (attempts < 0) {
                log.warn("Failed to claim task {} for worker {}", taskId, workerId);
                return Optional.empty();
            }
            return Optional.of((int) attempts);
        }
    }

    @Override
    public boolean complete(String taskId, String workerId, int expectedAttempts) {
        List<String> keys = List.of(
                RedisKeys.task(taskId),
                RedisKeys.statusSet(TaskStatus.RUNNING),
                RedisKeys.statusSet(TaskStatus.COMPLETED),
                RedisKeys.processingQueue(workerId)
        );
        List<String> args = List.of(
                taskId,
                workerId,
                String.valueOf(expectedAttempts),
                String.valueOf(System.currentTimeMillis())
        );
        try (Jedis jedis = jedisPool.getResource()) {
            long updated = ((Number) jedis.eval(completeScript, keys, args)).longValue();
            if (updated == 0) {
                log.warn("Rejected completion for task {} by worker {} (attempt {})",
                        taskId, workerId, expectedAttempts);
                return false;
            }
            return true;
        }
    }

    @Override
    public FailOutcome fail(String taskId, String workerId, int expectedAttempts, String errorMessage, long dueAtMs) {
        List<String> keys = List.of(
                RedisKeys.task(taskId),
                RedisKeys.statusSet(TaskStatus.RUNNING),
                RedisKeys.statusSet(TaskStatus.RETRY_WAIT),
                RedisKeys.statusSet(TaskStatus.DEAD),
                RedisKeys.processingQueue(workerId),
                RedisKeys.QUEUE_DELAYED,
                RedisKeys.QUEUE_DEAD
        );
        List<String> args = List.of(
                taskId,
                workerId,
                String.valueOf(expectedAttempts),
                errorMessage == null ? "Unknown error" : errorMessage,
                String.valueOf(dueAtMs),
                String.valueOf(System.currentTimeMillis())
        );
        try (Jedis jedis = jedisPool.getResource()) {
            long code = ((Number) jedis.eval(failScript, keys, args)).longValue();
            if (code == 1L) {
                return FailOutcome.RETRY_WAIT;
            }
            if (code == 2L) {
                return FailOutcome.DEAD;
            }
            log.warn("Rejected failure transition for task {} by worker {} (attempt {})",
                    taskId, workerId, expectedAttempts);
            return FailOutcome.REJECTED;
        }
    }

    @Override
    public int moveDueDelayedTasks(long nowMs, int batchSize) {
        List<String> keys = List.of(
                RedisKeys.QUEUE_DELAYED,
                RedisKeys.QUEUE_PENDING,
                RedisKeys.statusSet(TaskStatus.RETRY_WAIT),
                RedisKeys.statusSet(TaskStatus.PENDING)
        );
        List<String> args = List.of(
                String.valueOf(nowMs),
                String.valueOf(Math.max(1, batchSize))
        );
        try (Jedis jedis = jedisPool.getResource()) {
            return ((Number) jedis.eval(moveDueDelayedScript, keys, args)).intValue();
        }
    }

    @Override
    public RetryOutcome retryDeadTask(String taskId) {
        List<String> keys = List.of(
                RedisKeys.task(taskId),
                RedisKeys.statusSet(TaskStatus.DEAD),
                RedisKeys.statusSet(TaskStatus.PENDING),
                RedisKeys.QUEUE_DEAD,
                RedisKeys.QUEUE_PENDING
        );
        List<String> args = List.of(
                taskId,
                String.valueOf(System.currentTimeMillis())
        );
        try (Jedis jedis = jedisPool.getResource()) {
            long code = ((Number) jedis.eval(retryDeadScript, keys, args)).longValue();
            if (code == 1L) {
                return RetryOutcome.QUEUED;
            }
            if (code == -1L) {
                return RetryOutcome.NOT_FOUND;
            }
            return RetryOutcome.NOT_DEAD;
        }
    }

    @Override
    public void sendHeartbeat(String workerId, int ttlSeconds) {
        try (Jedis jedis = jedisPool.getResource()) {
            jedis.setex(RedisKeys.workerHeartbeat(workerId), ttlSeconds, String.valueOf(System.currentTimeMillis()));
            jedis.sadd(RedisKeys.WORKERS, workerId);
        }
    }

    @Override
    public Set<String> getKnownWorkers() {
        try (Jedis jedis = jedisPool.getResource()) {
            return jedis.smembers(RedisKeys.WORKERS);
        }
    }

    @Override
    public boolean isWorkerAlive(String workerId) {
        try (Jedis jedis = jedisPool.getResource()) {
            return jedis.exists(RedisKeys.workerHeartbeat(workerId));
        }
    }

    @Override
    public int reapDeadWorker(String workerId) {
        List<String> keys = List.of(
                RedisKeys.workerHeartbeat(workerId),
                RedisKeys.processingQueue(workerId),
                RedisKeys.WORKERS,
                RedisKeys.QUEUE_PENDING,
                RedisKeys.QUEUE_DEAD,
                RedisKeys.statusSet(TaskStatus.PENDING),
                RedisKeys.statusSet(TaskStatus.RUNNING),
                RedisKeys.statusSet(TaskStatus.DEAD)
        );
        List<String> args = List.of(
                workerId,
                String.valueOf(System.currentTimeMillis())
        );
        try (Jedis jedis = jedisPool.getResource()) {
            return ((Number) jedis.eval(reapWorkerScript, keys, args)).intValue();
        }
    }

    @Override
    public Map<TaskStatus, Long> countByStatus() {
        Map<TaskStatus, Long> counts = new EnumMap<>(TaskStatus.class);
        try (Jedis jedis = jedisPool.getResource()) {
            for (TaskStatus status : TaskStatus.values()) {
                counts.put(status, jedis.scard(RedisKeys.statusSet(status)));
            }
        }
        return counts;
    }

    @Override
    public List<Task> findTasks(TaskStatus status, int page, int size) {
        int safePage = Math.max(0, page);
        int safeSize = Math.min(Math.max(1, size), 100);
        Set<String> ids = new LinkedHashSet<>();
        try (Jedis jedis = jedisPool.getResource()) {
            if (status != null) {
                ids.addAll(jedis.smembers(RedisKeys.statusSet(status)));
            } else {
                for (TaskStatus s : TaskStatus.values()) {
                    ids.addAll(jedis.smembers(RedisKeys.statusSet(s)));
                }
            }
            List<Task> tasks = new ArrayList<>(ids.size());
            for (String id : ids) {
                Map<String, String> fields = jedis.hgetAll(RedisKeys.task(id));
                if (fields != null && !fields.isEmpty()) {
                    tasks.add(Task.fromHash(fields));
                }
            }
            tasks.sort(Comparator.comparingLong(Task::getUpdatedAt).reversed());
            int fromIndex = safePage * safeSize;
            if (fromIndex >= tasks.size()) {
                return List.of();
            }
            int toIndex = Math.min(fromIndex + safeSize, tasks.size());
            return List.copyOf(tasks.subList(fromIndex, toIndex));
        }
    }

    @Override
    public long countTasks(TaskStatus status) {
        try (Jedis jedis = jedisPool.getResource()) {
            if (status != null) {
                return jedis.scard(RedisKeys.statusSet(status));
            }
            long total = 0;
            for (TaskStatus s : TaskStatus.values()) {
                total += jedis.scard(RedisKeys.statusSet(s));
            }
            return total;
        }
    }

    @Override
    public List<String> getWorkerProcessingTasks(String workerId) {
        try (Jedis jedis = jedisPool.getResource()) {
            return jedis.lrange(RedisKeys.processingQueue(workerId), 0, -1);
        }
    }

    private static String loadScript(String resourcePath) {
        try (InputStream in = RedisTaskRepository.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("Lua script not found on classpath: " + resourcePath);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load Lua script: " + resourcePath, e);
        }
    }
}
