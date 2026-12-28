# Distributed Task Scheduler & Worker Engine

OOP with Java mini project (Java 17+, Spring Boot, Redis, Jedis, Maven, Docker Compose).

## Overview
Clients submit background tasks over REST. Tasks wait in Redis, multiple worker JVMs execute them with at-least-once delivery, failures are retried with exponential backoff, hopeless tasks move to a dead-letter queue, and a live dashboard displays everything.

## Architecture
- common: shared Task model, status enum, Redis key constants, and repository interface
- scheduler: REST API, delayed-task mover, reaper, and HTML/JS dashboard
- worker: task handlers, heartbeat thread, and worker loop

## Status
Work in progress.
