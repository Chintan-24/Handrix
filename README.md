# Handrix

**Handrix** is a Spring Boot web app for browsing, downloading, and live-tailing log and config files across many **local paths** and **remote Linux servers** over SSH. The bundled UI is served as static assets at the app root; the backend exposes a JSON/SSE API protected by HTTP Basic authentication.

## Features

- **Inventory-driven navigation** — Clients and applications are defined in `inventory.yml` (classpath or external file).
- **Local and remote entries** — `local: true` uses the filesystem on the machine running the app; otherwise JSch connects with SSH key auth.
- **File browsing** — Filtered views by `fileType`: logs, JARs, properties-style configs, or all files.
- **Download** — Stream files without loading them fully into memory.
- **Live tail** — Server-Sent Events (`text/event-stream`) for following log files.
- **SSH connection pool** — Reuses sessions per host with idle eviction and keep-alive.
- **Audit logging** — File list, download, and tail actions are recorded with the authenticated user.
- **Ops hooks** — Spring Actuator health (public) and cache introspection; admin endpoints for inventory reload and SSH pool stats.

## Tech stack

![Java](https://img.shields.io/badge/Java-25-orange?style=for-the-badge&logo=openjdk)
![Spring Boot](https://img.shields.io/badge/Spring_Boot-3.4.4-green?style=for-the-badge&logo=springboot)
![Gradle](https://img.shields.io/badge/Gradle-Build_Tool-02303A?style=for-the-badge&logo=gradle)
![Spring Security](https://img.shields.io/badge/Spring_Security-Auth-6DB33F?style=for-the-badge&logo=springsecurity)
![Caffeine](https://img.shields.io/badge/Caffeine-Cache-8B5CF6?style=for-the-badge)
![JSch](https://img.shields.io/badge/JSch-SSH-blue?style=for-the-badge)
![SnakeYAML](https://img.shields.io/badge/SnakeYAML-YAML_Parser-yellow?style=for-the-badge&logo=yaml)
![Linux](https://img.shields.io/badge/Linux-Servers-FCC624?style=for-the-badge&logo=linux)
![SSE](https://img.shields.io/badge/SSE-Streaming-red?style=for-the-badge)

## Requirements

- **JDK 25** (see `build.gradle` `java.toolchain`).
- **Gradle** — use the included wrapper (`gradlew` / `gradlew.bat`).

## Quick start

1. Copy or edit `src/main/resources/inventory.yml` so paths and hosts match your environment.
2. Set credentials in `src/main/resources/application.yml` (`spring.security.user.*`). Change the default password before any shared or production use.
3. For **remote** servers, configure `ssh.private-key-path` in `application.yml` and install the matching public key on each host.
4. Run the app:

   ```bash
   ./gradlew bootRun
   ```

   On Windows:

   ```bat
   gradlew.bat bootRun
   ```

5. Open `http://localhost:8080` in a browser. Sign in with the configured Basic auth user when prompted.

Default server port is **8080** (`server.port`).

## API overview

All routes below require **HTTP Basic** authentication except `/actuator/health`.

| Method | Path | Purpose |
|--------|------|---------|
| GET | `/api/inventory` | Full inventory list |
| GET | `/api/inventory/clients` | Client names |
| GET | `/api/inventory/clients/{client}/apps` | Applications for a client |
| GET | `/api/inventory/{client}/{application}` | Single entry |
| POST | `/api/admin/inventory/reload` | Reload `inventory.yml` and clear inventory cache |
| GET | `/api/files/{client}/{app}/logs` | List root `logsPath` |
| GET | `/api/files/{client}/{app}/custom?path=...` | List subdirectory under `logsPath` |
| GET | `/api/files/{client}/{app}/download?path=...` | Download file stream |
| GET | `/api/logs/{client}/{app}/tail?path=...&lines=...&timeoutMs=...` | SSE log tail (`lines` default 200) |
| GET | `/api/admin/pool/stats` | SSH pool session counts per connection key |
| DELETE | `/api/admin/pool/{key}` | Evict pool for `user@host:port` |
| GET | `/actuator/health` | Health (no auth) |
| GET | `/actuator/info`, `/actuator/caches` | Actuator (auth required with default security) |
