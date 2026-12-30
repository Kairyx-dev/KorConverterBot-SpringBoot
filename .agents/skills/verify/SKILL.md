---
name: verify
description: "Drive and verify the real KorConverterBot-SpringBoot application end to end: launch bootJar with disposable PostgreSQL 17 and a local Discord Gateway/REST simulator, verify readiness with doctor, exercise Discord message conversion, slash commands (/ignore, /unignore, /version, /eco), database persistence, and Spring Boot Actuator metrics, and capture durable proof artifacts. Reach for this whenever proving user-facing bot behavior, persistence side effects, or operational health."
---

# Verify KorConverterBot-SpringBoot

KorConverterBot-SpringBoot is a Discord 영타→한글 (QWERTY-to-Korean) conversion bot built with Spring Boot 4, Java 25, JDA 6.7, jOOQ, and Flyway on PostgreSQL.

- **Primary surface:** Discord Gateway v10 & REST API v10 — guild text channel messages (`MessageListener`) and slash commands `/version`, `/eco`, `/ignore`, `/unignore` (`CommandListener`).
- **Secondary surface:** Spring Boot Actuator HTTP endpoints on the management port (`/actuator/health`, `/actuator/info`, `/actuator/metrics`).
- **Persistence surface:** PostgreSQL (`ignore_user`, `message_log`, `flyway_schema_history`) managed by Flyway migrations `V001`–`V005`.

All driving runs through `.agents/skills/verify/scripts/control-kor-bot` against the **unmodified** `korConverter/boot/build/libs/boot-<version>.jar` using its embedded `application.yml` and `logback-spring.xml` defaults. Only Discord's external network boundary (`discord.com` and `gateway.discord.gg`) — and optionally OpenObserve's OTLP/HTTP endpoint when `--with-otlp` is enabled — is simulated locally by `discord_sim.py` (and `otlp_stub.py`) via JVM-scoped `-Djdk.net.hosts.file`, `-DsocksProxyHost`, and a disposable truststore — no production code is patched and no traffic leaves `127.0.0.1`.

Read [`features/README.md`](features/README.md) before driving features.

## Launch

Start an isolated verification stack (disposable `postgres:17-alpine` container, local Discord Gateway/REST simulator, and the real `bootJar`):

```bash
export KOR_VERIFY_RUN_ID="verify-$(date +%Y%m%d-%H%M%S)-$$"
.agents/skills/verify/scripts/control-kor-bot launch --run-id "$KOR_VERIFY_RUN_ID"
```

Pass `--rebuild` after code changes so `./gradlew :boot:bootJar` rebuilds `korConverter/boot/build/libs/boot-<version>.jar` first:

```bash
.agents/skills/verify/scripts/control-kor-bot launch --run-id "$KOR_VERIFY_RUN_ID" --rebuild
```

Pass `--with-otlp` to also start the lightweight local OTLP/HTTP receiver stub (`otlp_stub.py`, `POST /api/default/v1/{logs,metrics,traces}`) and inject `BOT_OTLP_ENABLED=true`, `BOT_OTLP_ENDPOINT`, `BOT_OTLP_AUTH_HEADER`, and `--management.otlp.metrics.export.step=2s` so 3-signal Protobuf+`gzip` export and OpenObserve headers can be verified end to end:

```bash
.agents/skills/verify/scripts/control-kor-bot launch --run-id "$KOR_VERIFY_RUN_ID" --with-otlp
```

What `launch` does and how it determines readiness:

1. **Java 25 toolchain resolution:** locates a Java 25+ runtime (`$JAVA_HOME`, `PATH`, `~/.gradle/jdks/*`, or `/usr/lib/jvm/*`) and matching `keytool`.
2. **Disposable PostgreSQL 17:** starts `kor-bot-verify-pg-<RUN_ID>` (`postgres:17-alpine`) on a dynamic free localhost port from an empty database and waits until PostgreSQL accepts TCP `SELECT 1` queries (avoiding the transient init-phase readiness false positive).
3. **Local Discord simulator (and optional OTLP stub):** generates a disposable self-signed cert (`SAN=DNS:discord.com,DNS:gateway.discord.gg`) + JKS truststore under `/tmp/kor-bot-verify-<RUN_ID>/certs/`, writes `/tmp/kor-bot-verify-<RUN_ID>/hosts`, and starts `discord_sim.py` on dynamic localhost SOCKS5 and HTTP control ports with a per-run token `verify-token-<RUN_ID>`. When `--with-otlp` is passed, also starts `otlp_stub.py` on a dynamic localhost port.
4. **Real Spring Boot app:** starts `java -jar korConverter/boot/build/libs/boot-<version>.jar` using its embedded `application.yml` and `logback-spring.xml` (no external `--spring.config.location` and no OTLP-disabling CLI flags) with dynamic `--server.port` and `--management.server.port` plus `BOT_DATASOURCE_URL`, `BOT_DATASOURCE_USERNAME`, `BOT_DATASOURCE_PASSWORD`, `BOT_TOKEN=verify-token-<RUN_ID>`, and `TZ=Asia/Seoul`. By default, `BOT_OTLP_ENABLED` is `false` and `BOT_LOGGING_FILE_ENABLED` is `false`, so no `log/` directory is created and no OTLP connection errors occur. When `--with-otlp` is passed, `BOT_OTLP_ENABLED=true`, `BOT_OTLP_ENDPOINT`, `BOT_OTLP_AUTH_HEADER`, and `--management.otlp.metrics.export.step=2s` are injected.
5. **Usable readiness gate:** `launch` exits `0` only after ALL three checks pass:
   - Flyway `flyway_schema_history` shows migration `005` with `success = true`.
   - `GET http://127.0.0.1:<management_port>/actuator/health` returns HTTP `200` with `"status": "UP"`.
   - Simulator `/status` reports `"gateway_ready": true` AND `registered_commands` equals `["eco", "ignore", "unignore", "version"]`.

**Concurrent isolation:** multiple runs can execute side by side because every run uses a distinct `--run-id`, dynamic free ports, its own Postgres container, `/tmp/kor-bot-verify-<RUN_ID>/` scratch directory, and `/tmp/kor-bot-verify-evidence/<RUN_ID>/` evidence directory. Always pass `--run-id` (or set `KOR_VERIFY_RUN_ID`) and never drive an instance started by another run.

**Teardown:** always run `cleanup` when finished or after any failed launch/drive:

```bash
.agents/skills/verify/scripts/control-kor-bot cleanup --run-id "$KOR_VERIFY_RUN_ID"
```

## Doctor

Run this read-only check before your first drive and whenever anything looks off:

```bash
.agents/skills/verify/scripts/control-kor-bot doctor --run-id "$KOR_VERIFY_RUN_ID"
```

`doctor` exits `0` (`"healthy": true`) only when every check passes:

- `sim_process` and `bot_process` (plus `otlp_stub_process` when launched with `--with-otlp`): exact PIDs from `state.json` are alive and `/proc/<pid>/cmdline` matches `discord_sim.py`, `boot-<version>.jar`, and (if enabled) `otlp_stub.py`.
- `build_match`: on-disk `boot-<version>.jar` SHA-256 matches the running instance (catches stale processes after a rebuild).
- `postgres_container`: exact Docker container ID is running.
- `flyway_schema`: latest `flyway_schema_history` row is version `005` with `success: true`.
- `actuator_health`: `GET /actuator/health` returns `200` with `"status": "UP"`.
- `actuator_info`: `GET /actuator/info` returns `200` with `build.artifact == "boot"` and `build.version` matching the launched JAR.
- `discord_gateway`: `gateway_ready == true`, `presence_status == "online"`, and `registered_commands == ["eco", "ignore", "unignore", "version"]`.
- `no_log_dir`: no `log/` directory was created inside the bot's working directory (`/tmp/kor-bot-verify-<RUN_ID>/log` does not exist), proving embedded `logback-spring.xml` keeps file logging disabled by default.
- `no_otlp_errors`: `bot.log` contains zero OTLP / port `4318` connection or export errors.
- `prometheus_removed`: `GET /actuator/prometheus` returns HTTP `404` (confirming `prometheus` is not exposed).

If `doctor` fails with `build_match: false`, run `cleanup` and `launch --rebuild`.

## Drive

All user-facing journeys are mapped under [`features/`](features/README.md). Use these `control-kor-bot` subcommands with the seeded guild (`100000000000000001`, `"Verify Guild"`) and channel aliases (`general` = `200000000000000001`, `secondary` = `200000000000000002`, `dm` = `290000000000000001`):

- **Send a Discord message** (`MESSAGE_CREATE`):
  ```bash
  .agents/skills/verify/scripts/control-kor-bot send-message \
    --run-id "$KOR_VERIFY_RUN_ID" \
    --channel general \
    --content "dkssudgktpdy" \
    --save-evidence message-conversion/hello.json
  ```
- **Invoke a Discord slash command** (`INTERACTION_CREATE` for `version`, `eco`, `ignore`, `unignore`, or any unknown name):
  ```bash
  .agents/skills/verify/scripts/control-kor-bot slash \
    --run-id "$KOR_VERIFY_RUN_ID" \
    --command ignore \
    --channel general \
    --save-evidence ignore-user-commands/ignore.json
  ```
- **Inspect simulated Discord channel history** (read-only):
  ```bash
  .agents/skills/verify/scripts/control-kor-bot channel-state \
    --run-id "$KOR_VERIFY_RUN_ID" \
    --channel general \
    --save-evidence message-conversion/channel.json
  ```
- **Inspect PostgreSQL tables** (read-only, `ignore_user`, `message_log`, `flyway_schema_history`, or `--sql`):
  ```bash
  .agents/skills/verify/scripts/control-kor-bot db-query \
    --run-id "$KOR_VERIFY_RUN_ID" \
    --table message_log \
    --save-evidence message-conversion/db-message-log.json
  ```
- **Inspect Spring Boot Actuator** (read-only):
  ```bash
  .agents/skills/verify/scripts/control-kor-bot actuator \
    --run-id "$KOR_VERIFY_RUN_ID" \
    --endpoint metrics/converter.message.convert \
    --save-evidence actuator-observability/metric-convert.json
  ```
- **Inspect received OTLP/HTTP signals and OpenObserve headers** (read-only, requires `launch --with-otlp`):
  ```bash
  .agents/skills/verify/scripts/control-kor-bot otlp-summary \
    --run-id "$KOR_VERIFY_RUN_ID" \
    --save-evidence actuator-observability/otlp-summary.json
  ```
- **Reset DB and simulated channel history between journeys** (without restarting the app):
  ```bash
  .agents/skills/verify/scripts/control-kor-bot reset --run-id "$KOR_VERIFY_RUN_ID"
  ```

## Evidence

Proof artifacts are saved under `/tmp/kor-bot-verify-evidence/<RUN_ID>/` (or the path passed to `launch --evidence-dir <dir>`). Pass `--save-evidence <relative/path.json>` on `doctor`, `send-message`, `slash`, `channel-state`, `db-query`, `actuator`, and `otlp-summary` calls.

**Proof standards:**

- **Real user path:** drive messages and slash commands through Discord Gateway events (`send-message`, `slash`), never by calling internal Java methods or test-only endpoints.
- **Action + resulting state:** every proof records both the dispatched input and the resulting Discord REST calls (`DELETE`, `GET`, `POST`, `PATCH`, interaction callback) plus the updated channel state.
- **Side effects verified:** confirm PostgreSQL persistence (`message_log` rows for message conversion, `ignore_user` rows for `/ignore` and `/unignore`), Actuator metrics (`converter.*` Observation timers), and (in `--with-otlp` runs) 3-signal OTLP/HTTP Protobuf+`gzip` payloads and OpenObserve headers (`Authorization`, `stream-name` on Logs/Traces) alongside user-visible Discord replies.
- **External boundary isolation:** only Discord's external API (`discord.com`, `gateway.discord.gg`) — and optionally the OTLP/HTTP endpoint under `--with-otlp` — is simulated at the network boundary. All production code (JDA 6.7, listeners, Micrometer Observation + TransactionTemplate proxies, UseCases, Domain Service/Aggregate, jOOQ, Flyway, PostgreSQL 17, Actuator, embedded `application.yml` & `logback-spring.xml`) runs unmodified.
- **What this harness does NOT cover:** live Discord server role/channel permission ACLs, Discord desktop/mobile client embed rendering, and live OpenObserve server query/UI indexing (`deploy/docker-compose.monitoring.yml`). `--with-otlp` validates wire-level OTLP/HTTP Protobuf+`gzip` delivery and OpenObserve headers locally without requiring an OpenObserve container.

## Cleanup

Tear down everything the run created while preserving all proof artifacts:

```bash
.agents/skills/verify/scripts/control-kor-bot cleanup --run-id "$KOR_VERIFY_RUN_ID"
```

Cleanup rules:

- Sends `SIGTERM` (then `SIGKILL` after 8 s) **only** to the exact `bot`, `sim`, and (if started) `otlp_stub` PIDs recorded in `/tmp/kor-bot-verify-<RUN_ID>/state.json` after verifying `/proc/<pid>/cmdline`. Never kills by process name (`pkill`/`killall`).
- Runs `docker rm -f <exact_container_id>` on the single PostgreSQL container created by this run.
- Deletes `/tmp/kor-bot-verify-<RUN_ID>/` (scratch certs, hosts file, logs, `state.json`).
- **Never deletes** `/tmp/kor-bot-verify-evidence/<RUN_ID>/` (or `--evidence-dir`). Always confirm `evidence_dir_preserved: true` and your expected `evidence_files` in the cleanup JSON output.
- Always run `cleanup` after failed iterations too so failed attempts never strand containers, processes, or ports.

## Helpers

All helpers are executable Python 3 standard-library scripts (no pip packages required):

- **`.agents/skills/verify/scripts/control-kor-bot`** — primary driver CLI. Subcommands: `launch`, `doctor`, `send-message`, `slash`, `channel-state`, `db-query`, `actuator`, `otlp-summary`, `reset`, `cleanup`. Run `.agents/skills/verify/scripts/control-kor-bot <subcommand> --help` for full flags.
- **`.agents/skills/verify/scripts/discord_sim.py`** — local Discord Gateway v10 (`zlib-stream` WebSocket) + REST API v10 (SOCKS5 + TLS SNI) + HTTP control plane simulator, spawned and stopped automatically by `control-kor-bot`. Direct invocation is only needed when debugging the simulator itself:
  ```bash
  .agents/skills/verify/scripts/discord_sim.py \
    --socks-port <port> --control-port <port> \
    --cert <path.crt> --key <path.key> --token <token>
  ```
- **`.agents/skills/verify/scripts/otlp_stub.py`** — lightweight local OTLP/HTTP Protobuf receiver (`POST /api/default/v1/{logs,metrics,traces}`, `GET /_summary`, `GET /health`), spawned and stopped automatically by `control-kor-bot launch --with-otlp` and `cleanup`.
