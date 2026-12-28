# Audit: Distributed Task Scheduler & Worker Engine

## Verdict
The plan is good: clear scope, sensible phases and a strong live demo. Fix the critical items before writing code. MASTER_PROMPT.md and PHASE_PROMPTS.md already include these fixes.

## Critical (the design would break or an examiner can catch it)

| # | Problem | Fix |
|---|---|---|
| C1 | "Each task runs exactly once" cannot be guaranteed. If a worker sends an email and dies before saving COMPLETED, the task runs again. | Claim **at-least-once** delivery. One worker owns a task at a time, stale results are rejected, and handlers are safe to repeat. |
| C2 | One shared `queue:processing` list cannot tell the reaper which tasks a dead worker held. | One list per worker: `queue:processing:{workerId}`. |
| C3 | An expired `worker:{id}` key vanishes, so the reaper cannot discover who died. | Keep a `workers` set and check each member's heartbeat key. |
| C4 | A slow or disconnected worker is declared dead, the task is reassigned, then the old worker overwrites the new result. | Before completing or failing, check the task's owner and attempt number in a Lua script. |
| C5 | Backoff is inconsistent: the text says 1s, 2s, 4s but the formula `2^attempt` gives 2s first if attempts start at 1. | `delay = 2^(attempt-1)` seconds. With 5 attempts: 1, 2, 4, 8, then DEAD. |
| C6 | Save-then-enqueue, delayed-to-pending, fail and requeue are multi-step. A crash in between loses or duplicates tasks. | Make each transition one Lua script. |
| C7 | A task that crashes its worker every time could be requeued forever. | Count the attempt when the task is claimed, and apply the maximum during recovery too. |
| C8 | A long task could block heartbeats. | Send heartbeats from a separate thread. |

## Important

| # | Problem | Fix |
|---|---|---|
| I1 | `LMOVE` is already atomic, so an extra lock adds little. Redisson plus Jedis/Lettuce means two clients to learn. | Use Jedis, `BLMOVE` and Lua ownership checks. No Redisson. Needs Redis 6.2 or later. |
| I2 | The dashboard shows "failed", but no such status is defined. | Statuses: PENDING, RUNNING, RETRY_WAIT, COMPLETED, DEAD. |
| I3 | There is no way to list or count tasks by status. | One set per status: `tasks:status:{STATUS}`. |
| I4 | Redis data can be lost on restart. | Turn on AOF and use a Docker volume. |
| I5 | No input validation or task lookup endpoint. | Validate type and payload size; add `GET /tasks/{id}`. |
| I6 | Ctrl+C runs Java shutdown hooks, so it is not a true crash. | Demo with `docker kill`. |
| I7 | "Retry" on a dead task is undefined. | Reset attempts to 0 and move it from dead to pending. |

## OOP coverage (important for an OOP with Java course)
The plan is mostly infrastructure and shows little OOP. Add:
- **Interface and polymorphism:** `TaskHandler`, implemented by `SendEmailHandler` and `ResizeImageHandler`, chosen from a registry instead of a `switch`.
- **Strategy:** `RetryPolicy`, implemented by `ExponentialBackoff`.
- **Encapsulation:** a `Task` class with controlled state changes and a `TaskStatus` enum.
- **Abstraction and inheritance:** `AbstractTaskHandler` for shared logging and timing.
- **Exceptions:** `TaskExecutionException`.

## Team split
Person 1 has only Phase 1, which everyone does together. Suggested split:
- **Person 1:** API, task model, OOP design, stats endpoints
- **Person 2:** worker, pickup, heartbeats
- **Person 3:** retries, dead-letter queue, delayed mover, reaper
- **Person 4:** dashboard, Docker, demo

With 3 people, share Person 4's work.

## Scope advice
Finish Phases 1 to 5 before any extra. For Phase 6, the "kill worker" demo is visual but needs access to Docker from the app, so killing from a terminal is safer. Priority queues are a simpler extra.

## Likely viva questions
- Why can't you promise exactly-once?
- What happens if the scheduler stops? (Workers drain pending tasks; retries and recovery wait until it returns.)
- What happens if Redis stops? (Everything pauses; it is a single point of failure.)
- Why Lua scripts?
