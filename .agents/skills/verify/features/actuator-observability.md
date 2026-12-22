# Actuator observability

Actuator observability exposes operational health, build metadata, and Micrometer UseCase Observation metrics on the separate management HTTP port (`management.server.port`, configured as `8081` in `runtime/cfg/application.yml` and bound to a dynamic localhost port during isolated verification).

## Sub-features

- `actuator-health` reports `UP` on `/actuator/health`, exercising `DatabaseHealthIndicator` (`SELECT 1` via jOOQ) and exposing `liveness` and `readiness` health groups.
- `actuator-info` reports Spring Boot `BuildProperties` (`artifact`, `group`, `name`, `version`, `time`) on `/actuator/info`.
- `actuator-metrics-usecases` records Micrometer Observation timers for `converter.message.convert`, `converter.ignore-user.check`, `converter.ignore-user.add`, and `converter.ignore-user.remove` when driven through Discord events.

## How to get to it (user POV)

- Query `GET http://<host>:<management_port>/actuator/health` (also used by Docker Compose's container healthcheck).
- Query `GET http://<host>:<management_port>/actuator/info` to confirm the deployed artifact and version.
- Query `GET http://<host>:<management_port>/actuator/metrics` and `GET /actuator/metrics/<name>` to inspect UseCase execution counts and durations.

## Driving it with control-kor-bot

Preconditions:

- `control-kor-bot doctor --run-id "$KOR_VERIFY_RUN_ID"` reports `"healthy": true`.
- `control-kor-bot reset --run-id "$KOR_VERIFY_RUN_ID"` has restored baseline state.

- **Check health endpoint.** Run `.agents/skills/verify/scripts/control-kor-bot actuator --run-id "$KOR_VERIFY_RUN_ID" --endpoint health --save-evidence actuator-observability/01-health.json`. `status_code` is `200` and `body.status` is `"UP"` with groups `["liveness", "readiness"]`.
- **Check build info endpoint.** Run `.agents/skills/verify/scripts/control-kor-bot actuator --run-id "$KOR_VERIFY_RUN_ID" --endpoint info --save-evidence actuator-observability/02-info.json`. `status_code` is `200` and `body.build.artifact` is `"boot"` with `body.build.version` matching the built version (`2.2.1`).
- **Exercise UseCases through Discord to populate Observation timers.** Run one message conversion and one `/ignore` → `/unignore` cycle:
  - `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel general --content "dkssud"`
  - `.agents/skills/verify/scripts/control-kor-bot slash --run-id "$KOR_VERIFY_RUN_ID" --command ignore --channel general`
  - `.agents/skills/verify/scripts/control-kor-bot slash --run-id "$KOR_VERIFY_RUN_ID" --command unignore --channel general`
- **Verify UseCase Observation metrics.** Query each UseCase timer via Actuator:
  - `.agents/skills/verify/scripts/control-kor-bot actuator --run-id "$KOR_VERIFY_RUN_ID" --endpoint metrics/converter.message.convert --save-evidence actuator-observability/03-metric-convert.json`
  - `.agents/skills/verify/scripts/control-kor-bot actuator --run-id "$KOR_VERIFY_RUN_ID" --endpoint metrics/converter.ignore-user.check --save-evidence actuator-observability/04-metric-check.json`
  - `.agents/skills/verify/scripts/control-kor-bot actuator --run-id "$KOR_VERIFY_RUN_ID" --endpoint metrics/converter.ignore-user.add --save-evidence actuator-observability/05-metric-add.json`
  - `.agents/skills/verify/scripts/control-kor-bot actuator --run-id "$KOR_VERIFY_RUN_ID" --endpoint metrics/converter.ignore-user.remove --save-evidence actuator-observability/06-metric-remove.json`
  Each returns `status_code: 200` with a `COUNT` measurement `>= 1.0`.

## Gotchas

- `converter.*` Micrometer timers only appear under `/actuator/metrics` **after** the corresponding UseCase has been invoked at least once in the current process lifetime. Querying them before driving a Discord event returns HTTP `404`.
- `runtime/cfg/application.yml` sets `management.endpoint.health.show-details: when-authorized`, so unauthenticated `GET /actuator/health` returns only `{"status":"UP","groups":["liveness","readiness"]}` without per-component details (`database`, `diskSpace`).
- Although `runtime/cfg/application.yml` lists `prometheus` in `management.endpoints.web.exposure.include`, check whether `micrometer-registry-prometheus` is on the classpath before asserting `/actuator/prometheus` returns `200` (if the Prometheus registry dependency is absent, Spring Boot omits the endpoint and returns `404`).
- In verification runs, OTLP export to `localhost:4318` is disabled (`--management.otlp.*.enabled=false`) so isolated runs stay self-contained without a Grafana LGTM container.
