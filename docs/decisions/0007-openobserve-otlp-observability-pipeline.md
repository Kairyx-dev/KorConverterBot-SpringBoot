# ADR-0007: OpenObserve OTLP/HTTP Protobuf 관측성 파이프라인·3단계 장애 계약·로컬 모니터링 스택

## Status
Accepted

## Context
기존 KorConverterBot의 관측성 구성은 Grafana LGTM 로컬 스택을 전제로 하며, 여러 운영 마찰이 누적되어 있었다.

- OTLP를 연동하지 않는 기본 실행 환경에서도 Micrometer OTLP 메트릭 익스포터가 `localhost:4318`로 폴백하면서
  주기적인 연결 실패 로그를 출력했다.
- Spring Boot 4.2.1의 `OpenTelemetryEnvironmentVariableEnvironmentPostProcessor`가 기본 활성(`true`) 상태여서
  호스트 셸이나 CI에 잔존한 `OTEL_*` 환경변수가 최상위 우선순위로 애플리케이션 OTLP 설정을 조용히 덮어쓸 위험이 있었다.
- `:configuration` 모듈의 `OpenTelemetryAppenderInstaller`는 `OpenTelemetry` 빈 존재를 무조건 가정해
  `OpenTelemetrySdkAutoConfiguration` 제외 등으로 빈이 없을 때 컨텍스트 기동이 깨질 수 있었다.
- 메트릭·로그·트레이스 3시그널의 전송 프로토콜, 압축, 인증 헤더, OpenObserve 스트림명 지정 규약이 명문화되어 있지 않았다.

관측성 파이프라인 개편을 위해 검토한 대안은 다음과 같다.

1. **Grafana LGTM(`grafana/otel-lgtm`) 로컬 스택 유지**:
   Prometheus·Loki·Tempo·Grafana를 한 컨테이너에 묶는 장점이 있으나, 실제 운영 수집 백엔드 목표인 OpenObserve의
   조직 경로(`/api/{org}/v1/*`), `Authorization` 헤더, `stream-name` 헤더 계약을 로컬에서 검증할 수 없어 기각했다.
2. **OTLP/gRPC(`5081`) 전송 채택**:
   OpenObserve는 HTTP(`5080`)와 gRPC(`5081`)를 모두 지원하지만, 3시그널 공통 호환성·리버스 프록시 친화성·단일 포트(`5080`)
   운영 단순성 측면에서 OTLP/HTTP Protobuf + `gzip`이 유리하므로 gRPC는 채택하지 않았다.
3. **`bot.otlp.org` 별도 프로퍼티 분리**:
   베이스 호스트와 조직명을 쪼개면 사용자가 OpenObserve UI에서 복사한 엔드포인트 URL을 수동 분해해야 한다.
   조직 경로를 포함한 단일 `bot.otlp.endpoint`(예: `http://openobserve:5080/api/default`)를 받아 Spring Boot
   `OtlpProperties#resolveEndpoint`의 `/v1/{metrics,traces,logs}` 자동 결합을 활용하는 편이 단순하므로 기각했다.
4. **`OTEL_*` 환경변수 자동 매핑 기본값(`true`) 유지**:
   개발자 셸이나 CI 러너에 우연히 남아 있는 `OTEL_EXPORTER_OTLP_ENDPOINT` 등이 `BOT_OTLP_*` 설정을 무음 덮어쓰는 사고를
   구조적으로 막을 수 없으므로 `management.opentelemetry.map-environment-variables: false`로 명시 차단한다.
5. **OpenObserve OTLP/HTTP Protobuf(`gzip`) 단일 파이프라인 + 3단계 계약 + 로컬 OpenObserve 스택 (채택)**:
   3시그널 전송 규약, 3단계 장애 격리 계약, 구조화 로그 브리지, 로컬 Compose 스택을 OpenObserve 기준으로 일원화한다.

## Decision

### 1. OpenObserve OTLP/HTTP Protobuf(`gzip`) 단일 전송 계약
- 메트릭·로그·트레이스 3시그널 모두 **OTLP/HTTP Protobuf**(`application/x-protobuf`) + `gzip` 압축으로
  OpenObserve `POST /api/{org}/v1/{metrics,traces,logs}`에 직전송한다.
- `:boot` 내장 `application.yml`에 다음 브리지를 고정한다:
  - `management.opentelemetry.map-environment-variables: false`: 셸/CI 잔존 `OTEL_*` 환경변수 매핑 차단.
  - `management.opentelemetry.otlp.endpoint: ${bot.otlp.endpoint:}`: 조직 경로 포함 전체 베이스 URL 전달.
  - `management.opentelemetry.otlp.compression: gzip`: 3시그널 공통 `gzip` 압축.
  - `management.opentelemetry.otlp.headers.Authorization: ${bot.otlp.auth-header:}`: Traces·Logs용 스킴 중립 인증 헤더(예: `Basic <base64>`).
  - `management.otlp.metrics.export.headers.Authorization: ${bot.otlp.auth-header:}`: Micrometer OTLP Metrics용 인증 헤더.
    `management.otlp.metrics.export.headers`가 비어 있으면 Micrometer `OtlpMetricsPropertiesConfigAdapter` / `OtlpConfig.headers()`가
    `System.getenv`로 셸/CI 잔존 `OTEL_EXPORTER_OTLP_*_HEADERS`를 직접 읽어 들일 수 있으므로,
    `management.opentelemetry.map-environment-variables: false`와 함께 명시 브리지해 3시그널 인증 헤더를 통일하고
    `OTEL_*` 헤더 환경변수 유입을 차단한다.
  - `management.opentelemetry.tracing.export.otlp.headers.stream-name: ${bot.otlp.stream-name:kor-converter-bot}`
  - `management.opentelemetry.logging.export.otlp.headers.stream-name: ${bot.otlp.stream-name:kor-converter-bot}`
    (OpenObserve 메트릭 스트림 규약을 해치지 않도록 Metrics 요청에는 `stream-name` 헤더를 첨부하지 않는다).
  - `management.tracing.sampling.probability: ${bot.tracing.sampling-probability:1.0}`
  - `management.otlp.metrics.export.enabled` / `management.tracing.export.otlp.enabled` / `management.logging.export.otlp.enabled`:
    모두 `${bot.otlp.enabled:false}`로 일괄 제어한다.
- 메트릭 푸시 주기는 Spring Boot 기본(`1m`), 리소스 속성은 `spring.application.name` 기반 `service.name` 자동 주입을
  기본값으로 유지하며, 필요 시 Spring 표준 키(`management.otlp.metrics.export.step`, `management.opentelemetry.resource-attributes.*`)로
  직접 오버라이드한다.

### 2. 3단계 비활성·fail-fast·graceful-degradation 계약
1. **비활성 기본값 (`bot.otlp.enabled=false`)**:
   3종 OTLP 익스포터 자동구성이 모두 스킵되어 네트워크 호출·경고 로그 0건과 `localhost:4318` 폴백 차단을 보장한다.
   `OpenTelemetry` SDK 빈은 유지되어 로컬 트레이스 컨텍스트와 로깅이 정상 동작한다.
2. **설정 누락 즉시 실패 (`bot.otlp.enabled=true` & `bot.otlp.endpoint` 미설정)**:
   플레이스홀더 `${bot.otlp.endpoint:}`가 빈 문자열로 해석되고 `OtlpProperties#resolveEndpoint`가 스킴 없는 경로(`/v1/...`)를
   생성하므로 OTel SDK 빌더 단계에서 기동 시점 fail-fast(`IllegalArgumentException`)한다.
3. **수집기 장애 격리 (`bot.otlp.enabled=true` & OpenObserve 미응답/장애)**:
   OTel `Batch*Processor`와 Micrometer `OtlpMeterRegistry`의 비동기 백그라운드 전송 기본 동작에 맡겨
   Discord 메시지 변환·슬래시 명령 처리와 `/actuator/health`에 영향을 주지 않는다(non-blocking graceful degradation).

### 3. 구조화 로그 연동 및 `OpenTelemetryAppenderInstaller` 방어
- `:boot` 내장 `logback-spring.xml`의 `OpenTelemetryAppender`(`2.34.0-alpha`)는 Logback `Encoder`를 거치지 않고
  `ILoggingEvent`를 OTLP `LogRecord`로 직접 변환해 SLF4J MDC(`mdcAttributesIncluded=*`)와
  SLF4J 2.0 KVP(`keyValuePairAttributesIncluded=*`), 실험적 속성(`captureExperimentalAttributes=true`),
  마커(`captureMarkerAttribute=true`)를 원본 타입 그대로 OpenObserve에 적재한다.
  매 로그 스택트레이스 생성 비용을 피하기 위해 `captureCodeAttributes`는 기본 비활성(`false`)을 유지한다.
- `:configuration`의 `OpenTelemetryAppenderInstaller`는
  `@AutoConfiguration(after = OpenTelemetrySdkAutoConfiguration.class)`와
  `@ConditionalOnBean(OpenTelemetry.class)`로 방어해 `OpenTelemetry` 빈이 부재하거나
  `management.opentelemetry.enabled=false` escape hatch를 적용한 환경에서도 컨텍스트 기동이 깨지지 않도록 보장한다.

### 4. 로컬 개발용 모니터링 Compose 스택 전환
- `deploy/docker-compose.monitoring.yml`을 Grafana LGTM에서 OpenObserve 공식 OSS 이미지
  (`public.ecr.aws/zinclabs/openobserve:latest`, 컨테이너명 `kor-converter-openobserve`)로 전환한다.
- HTTP/UI 포트 `5080:5080`만 단독 노출하고(gRPC `5081` 미노출), 데이터 영속성을 위해 named volume
  `openobserve_data:/data`(`ZO_DATA_DIR: /data`)를 연결한다.
- 헬스체크는 `curl -fsS http://localhost:5080/healthz || exit 1`을 사용하고 `bot` 서비스에
  `depends_on: openobserve: { condition: service_healthy }`를 선언한다.
- 로컬 기본 자격증명(`ZO_ROOT_USER_EMAIL` 기본 `root@example.com`, `ZO_ROOT_USER_PASSWORD` 기본 `Complexpass#123`)과
  `bot`용 `BOT_OTLP_ENABLED: "true"`, `BOT_OTLP_ENDPOINT: http://openobserve:5080/api/default`,
  `BOT_OTLP_AUTH_HEADER` 기본 Base64 자격증명(환경변수 오버라이드 허용)을 제공한다.

## Consequences
- Pro: 단일 엔드포인트·인증 헤더·스트림명 옵션만으로 메트릭·로그·트레이스 3시그널이 OpenObserve에 `gzip` Protobuf로 일괄 적재된다.
- Pro: 3단계 계약으로 미연동 환경의 잡음 제거, 설정 누락 조기 탐지, 수집기 장애 시 봇 서비스 무중단을 동시에 달성한다.
- Pro: `management.opentelemetry.map-environment-variables: false`와 `management.otlp.metrics.export.headers.Authorization` 명시 브리지로 셸/CI 잔존 `OTEL_*` 환경변수(Micrometer `OtlpConfig.headers()`의 `System.getenv` 폴백 포함)에 의한 무음 덮어쓰기를 구조적으로 차단한다.
- Pro: `OpenTelemetryAppenderInstaller`의 `@ConditionalOnBean(OpenTelemetry.class)` 방어로 OTel SDK 비활성/제외 시에도 안전하게 기동한다.
- Pro: 로컬 개발자가 운영과 동일한 OpenObserve OTLP/HTTP 파이프라인을 `docker-compose.monitoring.yml`로 즉시 검증할 수 있다.
- Con: `OTEL_*` 표준 환경변수를 직접 주입하던 기존 스크립트나 도구는 더 이상 동작하지 않으며 `BOT_OTLP_*` 또는 Spring 표준 키를 사용해야 한다.
- Con: OTLP/gRPC(`5081`)나 별도 OpenObserve 프로덕션 인프라 프로비저닝은 본 결정 범위에 포함되지 않는다.
