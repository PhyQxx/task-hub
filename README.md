<div align="center">
<img src="docs/taskhub-mark.svg" width="56" alt="Task Hub logo" />

# Task Hub

Project scheduling, task assignment, and daily progress in one team workspace.

English · [简体中文](README.zh-CN.md) · [Feature Guide](docs/FEATURES.md) · [Setup](docs/SETUP.md)

![Vue 3](https://img.shields.io/badge/Vue-3-42b883) ![Java 17](https://img.shields.io/badge/Java-17-e76f00) ![Spring Boot 3](https://img.shields.io/badge/Spring_Boot-3-6db33f)

</div>

[![Task Hub Gantt workspace rendered with demo data](docs/screenshots/workspace.png)](docs/FEATURES.md#gantt)

## Overview

- Use the shared top navigation to choose a view and project. Plan schedules and dependencies in Gantt, track status on the board or project-by-status matrix, and switch swimlanes to the member timeline to inspect ownership.
- Review project milestones and member workload, and log daily progress, plans, and blockers.
- System administrators can manage projects, tasks, and members and review cross-project status. Project permissions also apply to day-to-day operations.

## Repository

| Path | Contents |
| --- | --- |
| `frontend/` | Vue 3, Vite, Element Plus, Pinia, and dhtmlxGantt |
| `backend/` | Spring Boot 3.2, Java 17, MyBatis-Plus, MySQL, Redis, and WebSocket/STOMP |
| [docs/](docs/FEATURES.md) | Screenshots, role boundaries, and operating workflows |

## Run from source

See [Setup](docs/SETUP.md) for prerequisites and database initialization limits. With the backend configured, start the frontend with `cd frontend && npm ci && npm run dev`.

## License

No repository-level license file was found in this checkout. Dependency licenses apply separately.
