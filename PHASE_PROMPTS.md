# Phase prompts for Antigravity

Paste MASTER_PROMPT.md first. Then paste one phase at a time. Move on only after its checks pass and you have committed.

---

## Phase 0: Setup
```
Phase 0 only. Follow the master prompt.
1. Check my OS and the versions of Java, Maven, Git and Docker. Tell me what is missing and how to install it.
2. Create the Maven multi-module project (common, scheduler, worker) with a Maven wrapper.
3. Add .gitignore, .env.example, README skeleton and docker-compose.yml with only Redis (AOF, volume, 127.0.0.1:6379).
4. Verify: the build passes and Redis answers PING.
No business logic yet.
```
**Done when:** `mvnw verify` passes and Redis replies PONG.

## Phase 1: Basic queue
```
Phase 1 only.
- common: Task, TaskStatus, key names in one class, TaskRepository and RedisTaskRepository.
- scheduler: POST /tasks and GET /tasks/{id}, with validation; enqueue through a Lua script.
- worker: TaskHandler, AbstractTaskHandler, two fake handlers (sleep and log), HandlerRegistry.
- Worker loop with a generated worker ID: BLMOVE to its own processing list, claim script, run, complete script with owner and attempt check.
- On error for now, record the message and move the task to DEAD with a script.
- Unit tests for Task and the registry; one Testcontainers test from submit to COMPLETED.
Give me curl commands for my OS.
```
**Done when:** a submitted task goes PENDING, RUNNING, COMPLETED.

## Phase 2: Multiple workers and safe pickup
```
Phase 2 only.
- Make it easy to start 3 worker JVMs.
- Handle Redis disconnects with a short wait and reconnect, and finish the current task on graceful shutdown.
- Add a test that runs several workers on 100 tasks and counts executions per task ID. With no crashes, each count must be 1.
- Add a test showing that a completion with the wrong owner or attempt is rejected.
Explain why BLMOVE stops two workers taking the same task, and why this is still not exactly-once.
```
**Done when:** 100 tasks, 100 completions, work spread over 3 workers.

## Phase 3: Retries and dead-letter queue
```
Phase 3 only.
- RetryPolicy and ExponentialBackoff: 2^(attempts-1) seconds.
- Fail script: RETRY_WAIT in queue:delayed, or DEAD in queue:dead at maxAttempts.
- Delayed mover in the scheduler, every 500 ms, atomic.
- failRate in the payload for testing.
- POST /tasks/{id}/retry for DEAD tasks only.
- Tests for delays 1, 2, 4, 8, for DEAD after 5 attempts, and for manual retry.
```
**Done when:** a task with `failRate: 1` runs 5 times with growing gaps, then lands in DEAD.

## Phase 4: Heartbeats and crash recovery
```
Phase 4 only.
- Heartbeat thread in the worker (every 5s, TTL 15s).
- Reaper in the scheduler (every 5s) with an atomic recovery script.
- Include IDs sitting in a processing list that were never marked RUNNING.
- Tests: dead worker's task is requeued; a late result from the old worker is ignored; a task out of attempts goes to DEAD.
- Give me commands to force-kill one worker mid-task (not a graceful Ctrl+C).
```
**Done when:** you force-kill a worker on a 30s task and, after about 15 to 20 seconds, another worker takes it and finishes.

## Phase 5: Dashboard and Docker
```
Phase 5 only.
- GET /tasks?status=&limit=, GET /stats, GET /workers (alive or dead, current tasks).
- Single dashboard page: live counts, workers, recent tasks, dead-letter table with Retry, submit form. Refresh every 2s.
- Insert task data with textContent, never innerHTML.
- Dockerfiles; Compose with redis, scheduler and worker, so that "docker compose up --build --scale worker=3" works. No container_name on workers. Publish ports on 127.0.0.1 only.
```
**Done when:** one command starts everything and the dashboard updates live.

## Phase 6: Polish and demo
```
Phase 6 only.
- Add ONE extra: priority queues (high and normal), keeping heartbeats, retries and recovery working.
- README: setup, architecture diagram (Mermaid), class diagram (Mermaid), API, limitations.
- DEMO.md with a script: 50 tasks on 3 workers, failing tasks into the dead-letter queue, docker kill of a worker.
- A small load test that reports tasks per second, using real measured numbers only.
- Run all tests and review the code against the master prompt. List any gaps honestly.
```
**Done when:** you can run the whole demo from a fresh clone.

---

## If something breaks
```
Stop. Do not add features. Here is the exact command and full error: <paste>.
Find the root cause, explain it in simple words, make the smallest fix, rerun the tests and show the output.
```
