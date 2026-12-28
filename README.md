# Distributed Task Scheduler & Worker Engine

OOP with Java mini project (**Java 17**, **Spring Boot 3.5.16**, **Redis 7 (AOF)**, **Jedis**, **Maven**, **Docker Compose**).

Delivery guarantee: **at-least-once**, with one owner per task at a time (never exactly-once).

## Architecture

```mermaid
flowchart LR
    Client["Client / Dashboard (HTML+JS)"] -->|REST /tasks, /metrics, /workers| Scheduler["Scheduler (Spring Boot)"]
    Scheduler -->|enqueue.lua / retry_dead.lua| Redis["Redis (AOF)"]
    Scheduler -->|"DelayedTaskMover (500ms)"| Redis
    Scheduler -->|"DeadWorkerReaper (5s)"| Redis
    Redis -->|"BLMOVE + claim.lua"| Worker1["Worker JVM 1"]
    Redis -->|"BLMOVE + claim.lua"| Worker2["Worker JVM 2"]
    Worker1 -->|"complete.lua / fail.lua + Heartbeat (5s)"| Redis
    Worker2 -->|"complete.lua / fail.lua + Heartbeat (5s)"| Redis
```

## Modules
- `common`: `Task` (controlled state transitions), `TaskStatus`, `TaskExecutionException`, `RedisKeys`, `RetryPolicy` / `ExponentialBackoff`, `TaskRepository` / `RedisTaskRepository`, and atomic Lua scripts (`enqueue.lua`, `claim.lua`, `complete.lua`, `fail.lua`, `move_due_delayed.lua`, `retry_dead.lua`, `reap_worker.lua`).
- `scheduler`: REST API (`POST /tasks`, `GET /tasks/{id}`, `GET /tasks`, `POST /tasks/{id}/retry`, `GET /metrics`, `GET /workers`), `DelayedTaskMover` (500 ms), `DeadWorkerReaper` (5 s), and static dashboard (`http://127.0.0.1:8080/`).
- `worker`: `TaskHandler`, `AbstractTaskHandler`, `SendEmailHandler`, `ResizeImageHandler`, `HandlerRegistry`, `WorkerLoop` (reconnect + graceful shutdown), and `WorkerHeartbeat` (5 s interval, 15 s TTL).

## How to Run (Windows PowerShell)

1. Start Redis (AOF enabled, bound to `127.0.0.1:6379`):
   ```powershell
   docker-compose up -d
   ```
2. Build the project:
   ```powershell
   .\mvnw.cmd clean package -DskipTests
   ```
3. Start the Scheduler (serves API + Dashboard on `http://127.0.0.1:8080`):
   ```powershell
   Start-Process java -ArgumentList "-jar", "scheduler\target\scheduler-0.1.0-SNAPSHOT.jar"
   ```
4. Start 3 Worker JVMs:
   ```powershell
   .\scripts\start-workers.ps1 -Count 3
   ```
5. Open `http://127.0.0.1:8080` in your browser.
6. Stop workers when done:
   ```powershell
   .\scripts\stop-workers.ps1
   ```

## How to Test

Run all unit and Testcontainers integration tests:
```powershell
.\mvnw.cmd test
```

## Failure Scenarios Covered
- **Handler failure (`failRate`)**: Retries with exponential backoff (`1s, 2s, 4s, 8s`) via `queue:delayed` (`RETRY_WAIT`), then moves to `queue:dead` (`DEAD`) after `maxAttempts` (default 5).
- **Manual dead-letter retry**: `POST /tasks/{id}/retry` (or Dashboard **Retry** button) resets `attempts` to `0` for `DEAD` tasks and re-queues them as `PENDING`.
- **Worker crash / force-kill**: When a worker's `15s` heartbeat key expires, `DeadWorkerReaper` atomically requeues its `queue:processing:{workerId}` tasks (including unclaimed `PENDING` IDs) or moves exhausted tasks to `DEAD`. Late results from the old worker are rejected by `(owner, attempts)` checks.
- **Redis disconnect**: `WorkerLoop` catches `JedisException`, waits `1s`, and reconnects automatically when Redis returns.

## Limitations
- **At-least-once delivery**: If a worker crashes after performing an external side effect but before calling `complete.lua`, another worker will re-execute the task. Handlers should be idempotent.
- **Single-region Redis**: Redis is a single instance (with AOF persistence); high-availability Redis Sentinel/Cluster is out of scope.
- **Unauthenticated local dashboard**: Ports are bound to `127.0.0.1` for local development; production deployments should add authentication and TLS.
