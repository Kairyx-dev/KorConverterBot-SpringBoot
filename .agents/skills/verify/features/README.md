# KorConverterBot-SpringBoot verification map

This directory is the maintained source for verifying the user-facing and operational behavior of KorConverterBot-SpringBoot. Read this index before driving the app, then follow the matching feature file as the recipe.

## Baseline preconditions

- Launch an isolated verification stack with `.agents/skills/verify/scripts/control-kor-bot launch --run-id "$KOR_VERIFY_RUN_ID"`.
- Run `.agents/skills/verify/scripts/control-kor-bot doctor --run-id "$KOR_VERIFY_RUN_ID"` and require `"healthy": true` (Java 25 `bootJar` matching disk SHA-256, Postgres 17 running, Flyway `005` applied, Actuator `UP` and version match, Discord Gateway `READY` with `eco`, `ignore`, `unignore`, `version` registered, no `log/` dir created, zero OTLP/`4318` errors, and `/actuator/prometheus` returning `404`).
- Seeded Discord guild is `Verify Guild` (`100000000000000001`) with channels `general` (`200000000000000001`) and `secondary` (`200000000000000002`), each pre-seeded with one non-embed welcome message (`Welcome to #general`, `Welcome to #secondary`).
- Default simulated user is `alice` (`user_id=300000000000000001`, `global_name="Alice"`, guild `nickname="AliceNick"`).
- Baseline PostgreSQL tables `ignore_user` and `message_log` are empty.
- Never drive an instance that was not started by the current `--run-id`.

## Driving conventions

- Start every feature recipe from the baseline state by running `.agents/skills/verify/scripts/control-kor-bot reset --run-id "$KOR_VERIFY_RUN_ID"` before switching features.
- Pass `--run-id "$KOR_VERIFY_RUN_ID"` on every command so concurrent verification sessions never collide.
- Treat command names, option names, and Korean reply strings as literal.
- Drive Discord messages through `control-kor-bot send-message` and slash commands through `control-kor-bot slash`.
- Verify persistence side effects with `control-kor-bot db-query` and operational telemetry with `control-kor-bot actuator`.
- Do not delete proof artifacts under `/tmp/kor-bot-verify-evidence/<RUN_ID>/` during cleanup.

## Proof and skip reporting

- Capture both the dispatched user action and the resulting Discord, database, and/or Actuator state using `--save-evidence <feature>/<step>.json`.
- Message conversion proof includes the dispatched message, `original_deleted`, created/edited embed payload, simulated channel history, and matching `message_log` DB row.
- Slash command proof includes the interaction reply (`content`, `ephemeral` flag) and matching `ignore_user` DB table state.
- Mutation proof (`/ignore`, `/unignore`) includes a second read-only view (`db-query` and/or subsequent message conversion behavior).
- Report any unreachable or broken path with the exact command attempted and the observed failure or unmet precondition.
- Never weaken a journey or skip an entry point while claiming the feature passed.

## Feature entry contract

Each feature file starts with an H1 title and one paragraph describing the user-visible behavior. It then uses exactly four H2 sections in this order:

1. `Sub-features` lists short IDs with one line for each behavior.
2. `How to get to it (user POV)` lists every user entry point.
3. `Driving it with control-kor-bot` starts with `Preconditions:` and uses labeled bullets that pair each user action with an exact command and observable result.
4. `Gotchas` lists traps that can waste or invalidate a verification run.

Keep internal implementation details out of the map. Name only user paths, stable handles, required state, commands, and observable proof.

## Features

- [Message conversion](./message-conversion.md) covers QWERTY-to-Korean conversion in guild channels, pink embed creation, consecutive same-author embed appending, non-convertible/bot/DM filtering, and `message_log` audit recording.
- [Ignore user commands](./ignore-user-commands.md) covers `/ignore` and `/unignore`, duplicate/not-found ephemeral errors, channel scoping, nickname fallback, and conversion suppression while ignored.
- [Utility slash commands](./utility-commands.md) covers `/version`, `/eco` (with and without `content`), and unknown slash command responses.
- [Actuator observability](./actuator-observability.md) covers `/actuator/health`, `/actuator/info`, `/actuator/prometheus` removal (`404`), Micrometer `converter.*` metrics recorded on the management port, and optional `--with-otlp` 3-signal OTLP/HTTP Protobuf+`gzip` export verification via `otlp-summary`.
