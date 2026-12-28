# Distributed Task Scheduler & Worker Engine

OOP with Java mini project (Java 17+, Spring Boot, Redis, Jedis, Maven, Docker Compose).

## Overview
Clients submit background tasks over REST. Tasks wait in Redis, multiple worker JVMs execute them with **at-least-once** delivery (one owner per task at a time), failures are retried with exponential backoff, hopeless tasks move to a dead-letter queue, and a live dashboard displays everything.

## Modules
- `common`: shared `Task` model, `TaskStatus` enum, Redis key constants, and repository contracts
- `scheduler`: REST API, delayed-task mover, dead-worker reaper, and HTML/JS dashboard
- `worker`: task handlers, heartbeat thread, and worker loop

## Prerequisites
- Java 17+
- Git
- Docker & Docker Compose
- Maven Wrapper (`.\mvnw.cmd` on Windows, `./mvnw` on Linux/macOS)

## Quickstart (Phase 0)
1. Copy `.env.example` to `.env` if you customize settings.
2. Start Redis:
   ```powershell
   docker-compose up -d
   ```
3. Verify Redis responds:
   ```powershell
   docker-compose exec redis redis-cli ping
   ```
4. Build and verify the Maven multi-module project:
   ```powershell
   .\mvnw.cmd verify
   ```

## Status
Phase 0: Project skeleton and Redis setup.
