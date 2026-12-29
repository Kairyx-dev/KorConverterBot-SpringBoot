# Spring Boot 4.2.1 OTLP 익스포터 및 OpenObserve(O2) 연동 사양 조사

- **연관 이슈**: [#120](https://github.com/Kairyx-dev/KorConverterBot-SpringBoot/issues/120) (`[Map #119 / Ticket-1]`)
- **검증 대상 버전** (`gradle/libs.versions.toml` 및 `spring-boot-dependencies-4.2.1.pom` 기준):
  - Spring Boot `4.2.1` (`spring-boot-starter-opentelemetry`, `spring-boot-opentelemetry`, `spring-boot-micrometer-metrics`, `spring-boot-micrometer-tracing`, `spring-boot-micrometer-tracing-opentelemetry`)
  - Micrometer `1.18.1` (`micrometer-registry-otlp`), Micrometer Tracing `1.8.1`
  - OpenTelemetry Java SDK `1.68.0` (`opentelemetry-exporter-otlp`)
  - OpenTelemetry Logback Appender `2.34.0-alpha` (`opentelemetry-logback-appender-1.0`)
  - OpenObserve `main` / 최신 릴리스 `v1.3.0` (`openobserve/openobserve`, `openobserve/openobserve-docs`)

---

## 핵심 요약

1. **OpenObserve OTLP/HTTP 엔드포인트**: 3개 시그널 모두 `POST /api/<org>/v1/{logs,metrics,traces}`(포트 `5080`)와 `Authorization: Basic <base64(email:password-or-token)>` 헤더를 사용한다. `stream-name` 헤더는 **Logs와 Traces에만** 적용(생략 시 `default`)되며, Metrics는 각 메트릭 이름이 개별 스트림이 된다. `organization` 헤더는 **gRPC(포트 `5081`) 전용 필수 메타데이터**다.
2. **프로토콜 공통 분모**: Micrometer `OtlpMeterRegistry`는 **OTLP/HTTP Protobuf(`application/x-protobuf`) 전용**이고, OTel Java SDK는 HTTP/JSON을 지원하지 않는다. 따라서 3대 시그널을 단일 전송 규격으로 통일하려면 **OTLP/HTTP Protobuf**를 사용해야 한다.
3. **Spring Boot `4.2.1` 공통 OTLP 프로퍼티 및 비활성화 함정**:
   - Spring Boot `4.2.0+`에서 도입된 `management.opentelemetry.otlp.{endpoint,headers,compression}` 하나로 Metrics·Traces·Logs 3개 익스포터가 베이스 URL(`/v1/{metrics,traces,logs}` 자동 결합)과 공통 인증 헤더를 공유한다.
   - **Tracing/Logging**은 엔드포인트 미설정 시 익스포터 빈이 생성되지 않지만(빈 문자열 `""` 바인딩 시 조건이 오동작하므로 키 자체를 생략하거나 토글 필요), **Metrics(`OtlpMetricsExportAutoConfiguration`)는 엔드포인트 미설정 시에도 `http://localhost:4318/v1/metrics`로 폴백**하며 `management.opentelemetry.enabled=false`로도 꺼지지 않는다. OpenObserve 미연동 환경에서는 `management.otlp.metrics.export.enabled=false`를 반드시 명시해야 한다.
   - Spring Boot `4.1.0+`의 `OpenTelemetryEnvironmentVariableEnvironmentPostProcessor`는 `OTEL_*` 환경변수를 `PropertySources.addFirst`로 최상위 우선순위 주입하므로 `application.yml`과 혼용 시 덮어쓰기에 주의해야 한다.
4. **OTel 로그 구조화 전송**: `OpenTelemetryAppender`는 Logback `Encoder`를 거치지 않고 `ILoggingEvent`를 OTLP `LogRecord`로 직접 변환한다. 콘솔/파일은 가독성 패턴을 그대로 유지하면 되며, OpenObserve는 수신한 `LogRecord`의 `Resource`·`attributes`(MDC·SLF4J 2.0 KVP 등)를 원본 타입(숫자/불리언/배열) 유지 + 소문자 `snake_case` 컬럼으로 자동 구조화한다. 단, `2.34.0-alpha`에서 `<captureMdcAttributes>`와 `<captureKeyValuePairAttributes>`는 `@Deprecated`이므로 `<mdcAttributesIncluded>` / `<keyValuePairAttributesIncluded>`를 사용해야 한다.
5. **로컬 Docker Compose**: OSS 공식 이미지 `public.ecr.aws/zinclabs/openobserve:latest`(또는 버전 고정 예: `:v1.3.0`), 포트 `5080`(HTTP/UI) / `5081`(gRPC 선택), `ZO_DATA_DIR=/data`, `ZO_ROOT_USER_EMAIL`, `ZO_ROOT_USER_PASSWORD`(8~128자·대/소문자·숫자·특수문자 각 1자 이상 필수), 헬스체크 `GET /healthz`.

---

## 1. OpenObserve(O2) OTLP 수집 API 사양

### 1.1 정확한 엔드포인트 및 기본 포트

OpenObserve 서버의 Axum HTTP 라우터와 수집 라우트 화이트리스트 기준 공식 OTLP 엔드포인트는 다음과 같다.

| 시그널 | OTLP/HTTP 경로 (기본 포트 `5080`, `ZO_HTTP_PORT`) | OTLP/gRPC (기본 포트 `5081`, `ZO_GRPC_PORT`) | 스트림 결정 방식 |
| --- | --- | --- | --- |
| **Logs** | `POST /api/{org_id}/v1/logs` | `LogsService/Export` | `stream-name` 헤더 (미지정 시 `default`) |
| **Metrics** | `POST /api/{org_id}/v1/metrics` | `MetricsService/Export` | 각 OTLP `metric.name`이 개별 메트릭 스트림 (`stream-name` 헤더 미사용) |
| **Traces** | `POST /api/{org_id}/v1/traces` (별칭: `/{org_id}/traces`, `/{org_id}/otel/v1/traces`) | `TraceService/Export` | `stream-name` 헤더 (미지정 시 `default`) |

- **1차 출처 (OpenObserve Rust 소스)**:
  - HTTP 라우터 등록: [`openobserve/openobserve` `src/api/http/src/handler/http/router/mod.rs` L2409–L2416](https://github.com/openobserve/openobserve/blob/main/src/api/http/src/handler/http/router/mod.rs) (`/{org_id}/v1/logs`, `/{org_id}/v1/metrics`, `/{org_id}/v1/traces`가 `/api` 하위에 마운트)
  - 수집 토큰 허용 라우트 테이블: [`openobserve/openobserve` `src/common/src/meta/ingestion_routes.rs` L110–L127](https://github.com/openobserve/openobserve/blob/main/src/common/src/meta/ingestion_routes.rs)
  - 기본 포트 설정: [`openobserve/openobserve` `src/config/src/config/mod.rs` L2130, L2201](https://github.com/openobserve/openobserve/blob/main/src/config/src/config/mod.rs) (`ZO_HTTP_PORT=5080`, `ZO_GRPC_PORT=5081`)
  - 단일 노드 최초 기동 시 기본 조직 ID는 `default`이다([`openobserve-docs` `docs/getting-started.md`](https://github.com/openobserve/openobserve-docs/blob/main/docs/getting-started.md)).

> **공식 문서 오기 주의 (`/v1/metrics` vs `/v1/metrics_json`)**  
> [`openobserve-docs/docs/ingestion/logs/otlp.md`](https://github.com/openobserve/openobserve-docs/blob/main/docs/ingestion/logs/otlp.md) 본문에 OTLP/HTTP 메트릭 경로가 `/api/<your-org>/v1/metrics_json`으로 적힌 단락이 있으나, 실제 OpenObserve Rust 라우터(`router/mod.rs` L2410, `ingestion_routes.rs` L116–L121)에는 `/api/{org_id}/v1/metrics`만 존재한다(네이티브 JSON 메트릭 경로는 `/api/{org_id}/ingest/metrics/_json`). 실제 OTLP 메트릭 전송에는 반드시 **`/api/{org_id}/v1/metrics`**를 사용해야 한다.

### 1.2 인증 및 라우팅 헤더

| 헤더 / 메타데이터 | HTTP | gRPC | 형식 및 동작 |
| --- | --- | --- | --- |
| `Authorization` | 필수 | 필수 | `Basic <base64(email:password-or-ingestion-token)>`. 셀프호스트 최초 기동 직후에는 `ZO_ROOT_USER_EMAIL:ZO_ROOT_USER_PASSWORD`의 Base64로 즉시 인증 가능하며, 운영에서는 UI(**Data sources**)에서 발급한 org ingestion token을 비밀번호 자리에 사용할 수 있다. |
| `stream-name` | 선택 (Logs/Traces) | 선택 (Logs/Traces) | 헤더 키는 `ZO_GRPC_STREAM_HEADER_KEY`(기본값 `"stream-name"`)로 설정되며 HTTP 핸들러(`otlp_logs_write`, `traces_write`)와 gRPC 핸들러가 같은 설정 키를 읽는다. 미지정 시 `"default"` 스트림에 적재된다. Metrics(`otlp_metrics_write`)는 이 헤더를 읽지 않는다. |
| `organization` | 불필요 (URL `{org_id}` 사용) | **필수** | 헤더 키는 `ZO_GRPC_ORG_HEADER_KEY`(기본값 `"organization"`). gRPC에서 누락되면 `Status::invalid_argument`로 즉시 거절된다. |

- **1차 출처**:
  - 기본 헤더 키: [`src/config/src/config/mod.rs` L2205–L2208](https://github.com/openobserve/openobserve/blob/main/src/config/src/config/mod.rs)
  - HTTP Logs 핸들러: [`src/api/ingest/src/request/logs/ingest.rs` L563–L577](https://github.com/openobserve/openobserve/blob/main/src/api/ingest/src/request/logs/ingest.rs)
  - HTTP Metrics 핸들러: [`src/api/ingest/src/request/metrics/ingest.rs` L136–L178](https://github.com/openobserve/openobserve/blob/main/src/api/ingest/src/request/metrics/ingest.rs)
  - HTTP Traces 핸들러: [`src/api/search/src/traces/mod.rs` L174–L220](https://github.com/openobserve/openobserve/blob/main/src/api/search/src/traces/mod.rs)
  - gRPC 인증 및 핸들러: [`src/api/grpc/src/handler/grpc/auth/mod.rs`](https://github.com/openobserve/openobserve/blob/main/src/api/grpc/src/handler/grpc/auth/mod.rs), [`src/api/grpc/src/handler/grpc/request/logs.rs`](https://github.com/openobserve/openobserve/blob/main/src/api/grpc/src/handler/grpc/request/logs.rs), [`src/api/grpc/src/handler/grpc/request/traces.rs`](https://github.com/openobserve/openobserve/blob/main/src/api/grpc/src/handler/grpc/request/traces.rs)
  - OTLP 로그 기본 스트림(`"default"`): [`src/core/src/logs/otlp.rs` L154–L156](https://github.com/openobserve/openobserve/blob/main/src/core/src/logs/otlp.rs)

### 1.3 프로토콜·인코딩·압축 지원 및 Micrometer / OTel SDK 제약

| 항목 | OpenObserve 서버 지원 | Spring Boot 4.2.1 클라이언트 지원 | 비고 / 제약 |
| --- | --- | --- | --- |
| **HTTP Protobuf** (`application/x-protobuf`) | Logs·Metrics·Traces 전체 지원 | **Metrics(Micrometer) · Traces(OTel) · Logs(OTel) 전체 지원** | **권장(유일한 3시그널 공통 전송 규격)**. Metrics·Traces 핸들러는 `content_type.eq("application/x-protobuf")`로 정확 일치 비교하므로 파라미터 없는 표준 MIME 사용 필수(Micrometer·OTel SDK 기본값이 정확히 일치). |
| **HTTP JSON** (`application/json`) | Logs·Metrics·Traces 전체 지원 | **미지원** | Micrometer `OtlpHttpMetricsSender`는 `application/x-protobuf` 하드코딩, OTel Java SDK는 HTTP/JSON 미구현([opentelemetry-java#3651](https://github.com/open-telemetry/opentelemetry-java/issues/3651), `OtlpTracingAutoConfiguration` Javadoc). |
| **gRPC** (HTTP/2 Protobuf, 포트 `5081`) | Logs·Metrics·Traces 전체 지원 | Traces·Logs만 지원 (`transport=grpc`), **Metrics 미지원** | Micrometer `OtlpMeterRegistry`는 HTTP 전용(`OtlpHttpMetricsSender`)이므로 gRPC 전환 시 메트릭만 HTTP로 분리되고, gRPC 시그널에는 별도 `organization` 메타데이터 헤더가 추가 필요. |
| **GZIP 압축** (`Content-Encoding: gzip`) | HTTP 라우터에 `tower_http::decompression::RequestDecompressionLayer` 적용 | 3시그널 모두 지원 (`management.opentelemetry.otlp.compression=gzip`) | 기본값은 `none`. 대용량 트래픽이 아니라면 기본 `none` 또는 `gzip` 모두 호환. |
| **Metrics Temporality & Histogram** | `Gauge`, `Sum`(Cumulative/Delta), `Histogram`(Explicit), `ExponentialHistogram`, `Summary` 모두 처리 | 기본 `CUMULATIVE` + `EXPLICIT_BUCKET_HISTOGRAM` | OpenObserve는 `aggregation_temporality` 문자열을 기록하고 PromQL 조회를 제공하므로 Micrometer 기본값(`CUMULATIVE`, `EXPLICIT_BUCKET_HISTOGRAM`) 유지를 권장. |

- **1차 출처**:
  - OpenObserve HTTP 압축 레이어: [`src/api/http/src/handler/http/router/mod.rs` L3384](https://github.com/openobserve/openobserve/blob/main/src/api/http/src/handler/http/router/mod.rs)
  - OpenObserve 메트릭 타입 및 Temporality 처리: [`src/core/src/metrics/otlp.rs` L319–L347, L1413–L1421](https://github.com/openobserve/openobserve/blob/main/src/core/src/metrics/otlp.rs)
  - Micrometer `OtlpHttpMetricsSender`: `io.micrometer:micrometer-registry-otlp:1.18.1` — `io/micrometer/registry/otlp/OtlpHttpMetricsSender.java` L55–L60 (`withContent("application/x-protobuf", ...)` 및 `CompressionMode.GZIP`)
  - OTel Java SDK HTTP/JSON 미지원 명시: `org.springframework.boot:spring-boot-micrometer-tracing-opentelemetry:4.2.1` — `OtlpTracingAutoConfiguration.java` 클래스 Javadoc

---

## 2. Spring Boot `4.2.1` OTLP 프로퍼티 사양

모든 프로퍼티 키·타입·기본값은 Spring Boot `4.2.1` JAR 내부 `META-INF/spring-configuration-metadata.json` 및 해당 `*Properties.java` / `*AutoConfiguration.java` 소스에서 직접 확인했다.

### 2.1 공통 OTLP 프로퍼티 (`management.opentelemetry.otlp.*`, `@since 4.2.0`)

Spring Boot `4.2.0`에 신설된 `OtlpProperties`(`org.springframework.boot.opentelemetry.autoconfigure.OtlpProperties`)는 **Metrics·Traces·Logs 3개 익스포터 모두에 공통 주입**된다.

| 프로퍼티 키 | 타입 | 기본값 | 동작 |
| --- | --- | --- | --- |
| `management.opentelemetry.otlp.endpoint` | `String` | `null` | 공통 OTLP 베이스 URL(예: `http://localhost:5080/api/default`). 신호별 `url`/`endpoint`가 미설정일 때 HTTP 전송 기준 자동으로 `v1/metrics`, `v1/traces`, `v1/logs`를 결합한다(`OtlpProperties#resolveEndpoint`, 끝 `/` 유무 자동 정규화). gRPC에서는 path를 붙이지 않는다. |
| `management.opentelemetry.otlp.headers` | `Map<String, String>` | `{}` | 3개 시그널 요청에 공통 첨부되는 HTTP 헤더(예: `Authorization`). 신호별 `headers`에 동일 키가 있으면 신호별 값이 우선한다(`OtlpProperties#mergeHeaders`). |
| `management.opentelemetry.otlp.compression` | `GZIP` \| `NONE` | `null` | 공통 페이로드 압축. 신호별 압축 설정이 우선하며, 모두 미설정 시 `NONE`이다(`OtlpProperties#resolveCompression`). |

- **1차 출처**:
  - `spring-boot-opentelemetry:4.2.1`: `org/springframework/boot/opentelemetry/autoconfigure/OtlpProperties.java`
  - Metrics 공유 확인: `spring-boot-micrometer-metrics:4.2.1` — `OtlpMetricsExportAutoConfiguration.java` L143 (`resolveEndpoint(url, "v1/metrics")`), `OtlpMetricsPropertiesConfigAdapter.java` L82 (`mergeHeaders`)
  - Tracing 공유 확인: `spring-boot-micrometer-tracing-opentelemetry:4.2.1` — `OtlpTracingConfigurations.java` L96 (`resolveEndpoint(endpoint, "v1/traces")`), L131 (`mergeHeaders`)
  - Logging 공유 확인: `spring-boot-opentelemetry:4.2.1` — `OtlpLoggingConfigurations.java` L96 (`resolveEndpoint(endpoint, "v1/logs")`), L131 (`mergeHeaders`)

### 2.2 시그널별 프로퍼티

#### A. Metrics (`management.otlp.metrics.export.*` — `OtlpMetricsProperties`)

`OtlpMetricsProperties`는 `StepRegistryProperties` → `PushRegistryProperties`를 상속한다(`spring-boot-micrometer-metrics:4.2.1`).

| 프로퍼티 키 | 타입 | 기본값 | 비고 |
| --- | --- | --- | --- |
| `management.otlp.metrics.export.enabled` | `boolean` | `true` | `@ConditionalOnEnabledMetricsExport("otlp")` 조건 키 (`management.defaults.metrics.export.enabled` 폴백) |
| `management.otlp.metrics.export.url` | `String` | `null` | 미설정 시 `management.opentelemetry.otlp.endpoint + "/v1/metrics"` → 그것도 없으면 `OtlpConfig.super::url` (`OTEL_EXPORTER_OTLP_METRICS_ENDPOINT` → `OTEL_EXPORTER_OTLP_ENDPOINT` → **`http://localhost:4318/v1/metrics`**) |
| `management.otlp.metrics.export.headers` | `Map<String, String>` | `null` | 공통 `management.opentelemetry.otlp.headers`와 병합 |
| `management.otlp.metrics.export.step` | `Duration` | `1m` | 메트릭 푸시 주기 |
| `management.otlp.metrics.export.connect-timeout` | `Duration` | `1s` | JDK `HttpClient` 연결 타임아웃 (`JdkClientHttpSender`) |
| `management.otlp.metrics.export.read-timeout` | `Duration` | `10s` | 요청 타임아웃(`connectTimeout + readTimeout`) |
| `management.otlp.metrics.export.batch-size` | `Integer` | `10000` | 요청당 최대 측정치 수 |
| `management.otlp.metrics.export.aggregation-temporality` | `CUMULATIVE` \| `DELTA` | `cumulative` | OpenObserve/PromQL 호환을 위해 기본값 `cumulative` 권장 |
| `management.otlp.metrics.export.compression-mode` | `NONE` \| `GZIP` | `none` | 공통 `management.opentelemetry.otlp.compression` 폴백 |
| `management.otlp.metrics.export.histogram-flavor` | `EXPLICIT_BUCKET_HISTOGRAM` \| `BASE2_EXPONENTIAL_BUCKET_HISTOGRAM` | `explicit-bucket-histogram` | 히스토그램 인코딩 |
| `management.otlp.metrics.export.base-time-unit` | `TimeUnit` | `milliseconds` | 기본 시간 단위 |
| `management.otlp.metrics.export.max-scale` / `max-bucket-count` | `int` | `20` / `160` | Exponential Histogram 전용 |
| `management.otlp.metrics.export.publish-max-gauge-for-histograms` | `Boolean` | `null` | 히스토그램 max 게이지 별도 발행 여부 |
| `management.otlp.metrics.export.meter.<name>.{histogram-flavor,max-bucket-count}` | `Map` | `{}` | 미터별 오버라이드 |
| `management.otlp.metrics.export.ssl.bundle` | `String` | `null` | Spring SSL 번들 이름 |

> **주의**: `management.otlp.metrics.export.resource-attributes` 키는 Spring Boot `4.2.1`에 **존재하지 않는다**. `OtlpMetricsPropertiesConfigAdapter#resourceAttributes()`는 공통 `management.opentelemetry.resource-attributes`를 읽어 `OpenTelemetryResourceAttributes`를 통해 적용한다.

#### B. Tracing (`management.opentelemetry.tracing.export.otlp.*` — `OtlpTracingProperties`)

`spring-boot-micrometer-tracing-opentelemetry:4.2.1` 기준. (구 `management.otlp.tracing.*` 및 `management.tracing.opentelemetry.export.*`는 모두 `[DEPRECATED]`.)

| 프로퍼티 키 | 타입 | 기본값 | 비고 |
| --- | --- | --- | --- |
| `management.opentelemetry.tracing.export.otlp.endpoint` | `String` | `null` | 미설정 시 `management.opentelemetry.otlp.endpoint + "/v1/traces"` (HTTP) |
| `management.opentelemetry.tracing.export.otlp.headers` | `Map<String, String>` | `{}` | 공통 `headers`와 병합 (예: `stream-name`) |
| `management.opentelemetry.tracing.export.otlp.transport` | `HTTP` \| `GRPC` | `http` | `OtlpHttpSpanExporter` vs `OtlpGrpcSpanExporter` 선택 |
| `management.opentelemetry.tracing.export.otlp.timeout` | `Duration` | `10s` | 전체 호출 타임아웃 |
| `management.opentelemetry.tracing.export.otlp.connect-timeout` | `Duration` | `10s` | 연결 타임아웃 |
| `management.opentelemetry.tracing.export.otlp.compression` | `GZIP` \| `NONE` | `none` | 공통 `compression` 폴백 |
| `management.opentelemetry.tracing.export.otlp.ssl.bundle` | `String` | `null` | SSL 번들 이름(SSL options 미지원) |
| `management.opentelemetry.tracing.export.{schedule-delay,timeout,max-batch-size,max-queue-size,include-unsampled}` | - | `5s` / `30s` / `512` / `2048` / `false` | `BatchSpanProcessor` 배치 파라미터 |
| `management.opentelemetry.tracing.sampler` / `management.tracing.sampling.probability` | - | `parent-based-trace-id-ratio` / `0.1` | 샘플링 전략 및 비율 |

#### C. Logging (`management.opentelemetry.logging.export.otlp.*` — `OtlpLoggingProperties`)

`spring-boot-opentelemetry:4.2.1` 기준. (구 `management.otlp.logging.*`는 모두 `[DEPRECATED]`.)

| 프로퍼티 키 | 타입 | 기본값 | 비고 |
| --- | --- | --- | --- |
| `management.opentelemetry.logging.export.otlp.endpoint` | `String` | `null` | 미설정 시 `management.opentelemetry.otlp.endpoint + "/v1/logs"` (HTTP) |
| `management.opentelemetry.logging.export.otlp.headers` | `Map<String, String>` | `{}` | 공통 `headers`와 병합 (예: `stream-name`) |
| `management.opentelemetry.logging.export.otlp.transport` | `HTTP` \| `GRPC` | `http` | `OtlpHttpLogRecordExporter` vs `OtlpGrpcLogRecordExporter` 선택 |
| `management.opentelemetry.logging.export.otlp.timeout` | `Duration` | `10s` | 전체 호출 타임아웃 |
| `management.opentelemetry.logging.export.otlp.connect-timeout` | `Duration` | `10s` | 연결 타임아웃 |
| `management.opentelemetry.logging.export.otlp.compression` | `GZIP` \| `NONE` | `none` | 공통 `compression` 폴백 |
| `management.opentelemetry.logging.export.otlp.ssl.bundle` | `String` | `null` | SSL 번들 이름(SSL options 미지원) |
| `management.opentelemetry.logging.export.{schedule-delay,timeout,max-batch-size,max-queue-size}` | - | `1s` / `30s` / `512` / `2048` | `BatchLogRecordProcessor` 배치 파라미터 (`OpenTelemetryLoggingProperties`) |
| `management.opentelemetry.logging.limits.{max-attributes,max-attribute-value-length}` | `int` | `128` / `Integer.MAX_VALUE` | `LogLimits` |

#### D. 공통 리소스 속성 (`management.opentelemetry.resource-attributes.*`)

`OpenTelemetryResourceAttributes` (`spring-boot-opentelemetry:4.2.1`)는 다음 우선순위로 리소스 속성을 조합해 Metrics·Traces·Logs 모두에 적용한다:
1. `OTEL_RESOURCE_ATTRIBUTES` 환경변수 (`k=v,k2=v2`, UTF-8 URI 디코딩)
2. `OTEL_SERVICE_NAME` 환경변수 (`service.name` 덮어쓰기)
3. `management.opentelemetry.resource-attributes.*` (최우선)
4. 미지정 기본값: `service.name` ← `spring.application.name` (없으면 `unknown_service`), `service.namespace` ← `spring.application.group`

### 2.3 엔드포인트 미설정 시 동작과 비활성화 토글 (중요 함정 4가지)

| 제어 대상 | 정확한 토글 키 | 기본값 | 평가 조건 클래스 |
| --- | --- | --- | --- |
| **Metrics OTLP** | `management.otlp.metrics.export.enabled` (전역 폴백: `management.defaults.metrics.export.enabled`) | `true` | `OnMetricsExportEnabledCondition` |
| **Traces OTLP** | `management.tracing.export.otlp.enabled` (전역 폴백: `management.tracing.export.enabled`) | `true` | `OnEnabledTracingExportCondition` |
| **Logs OTLP** | `management.logging.export.otlp.enabled` (전역 폴백: `management.logging.export.enabled`) | `true` | `OnEnabledLoggingExportCondition` |
| **OTel SDK 전체(Traces+Logs)** | `management.opentelemetry.enabled` | `true` | `ConditionalOnEnabledOpenTelemetry` (`OpenTelemetrySdkAutoConfiguration`, `OpenTelemetryLoggingAutoConfiguration`, `OpenTelemetryTracingAutoConfiguration`) |

소스 코드 검증으로 확인된 **4가지 핵심 함정**:

1. **Metrics는 엔드포인트 미설정 시 자동 비활성화되지 않는다**:
   - `OtlpTracingConfigurations.ConnectionDetails`와 `OtlpLoggingConfigurations.ConnectionDetails`에는 `@Conditional(OtlpEndpointCondition.class)`가 붙어 있어 `endpoint`와 `management.opentelemetry.otlp.endpoint`가 모두 없으면 `ConnectionDetails`·`Exporter` 빈 자체가 등록되지 않는다.
   - 반면 **`OtlpMetricsExportAutoConfiguration`에는 엔드포인트 존재 조건이 전혀 없다**. URL을 생략해도 `OtlpMetricsPropertiesConfigAdapter#url()`이 `OtlpConfig.super::url` (`http://localhost:4318/v1/metrics`)로 폴백하므로 `OtlpMeterRegistry`가 매 `step`(1분)마다 `localhost:4318`로 연결을 시도하며 오류 로그를 남긴다.
   - 따라서 OpenObserve 미구성 환경에서 조용히 동작하게 하려면 **`management.otlp.metrics.export.enabled: false`**가 필수다.
2. **`management.opentelemetry.enabled: false`는 Micrometer `OtlpMeterRegistry`를 끄지 못한다**:
   - `OtlpMetricsExportAutoConfiguration`에 `@ConditionalOnEnabledOpenTelemetry` 애노테이션이 없기 때문이다. 메트릭 OTLP 전송 중단은 반드시 `management.otlp.metrics.export.enabled=false`(또는 `OTEL_METRICS_EXPORTER=none`)로 제어해야 한다.
3. **빈 문자열(`""`) 플레이스홀더 바인딩은 `OtlpEndpointCondition`을 깨뜨린다**:
   - `OtlpEndpointCondition`은 `@ConditionalOnProperty("management.opentelemetry.otlp.endpoint")`(기본 `havingValue=""`)를 사용한다.
   - `OnPropertyCondition#isMatch` (`spring-boot-autoconfigure:4.2.1`, L171–L176)는 `havingValue`가 비어 있을 때 속성값이 `"false"`만 아니면 **`true`를 반환**한다.
   - 따라서 `application.yml`에 `endpoint: ${OPENOBSERVE_OTLP_ENDPOINT:}`처럼 빈 문자열 기본값을 넣으면 조건이 `true`가 되고, `resolveEndpoint`가 `"/v1/traces"` / `"/v1/logs"` 같은 스킴 없는 URL을 만들어 OTel SDK 빌더에서 `IllegalArgumentException`으로 기동 실패한다.
   - **안전한 패턴**: 미연동 환경에서는 `endpoint` 키를 아예 두지 않거나(별도 프로파일/외부 설정으로만 제공), `management.tracing.export.otlp.enabled`·`management.logging.export.otlp.enabled`·`management.otlp.metrics.export.enabled` 3개 토글을 명시적으로 `false`로 두고 연동 시에만 `true`와 유효한 URL을 함께 주입한다.
4. **`OTEL_*` 환경변수 자동 매핑의 최상위 우선순위 (`OpenTelemetryEnvironmentVariableEnvironmentPostProcessor`, `@since 4.1.0`)**:
   - 기본 활성(`management.opentelemetry.map-environment-variables=true`)이며, `OTEL_EXPORTER_OTLP_ENDPOINT`, `OTEL_EXPORTER_OTLP_HEADERS`(W3C Baggage `k=v,k2=v2` 파싱, `%20` percent-decode 지원 — `W3CHeaderParser.java`), `OTEL_{METRICS,TRACES,LOGS}_EXPORTER`, `OTEL_SDK_DISABLED` 등을 변환해 `environment.getPropertySources().addFirst(...)`로 **Spring `application.yml`보다 높은 최상위 우선순위**에 등록한다.
   - 현재 `deploy/docker-compose.yml`에 남아 있는 `OTEL_EXPORTER_OTLP_ENDPOINT: ${OTEL_EXPORTER_OTLP_ENDPOINT:-http://localhost:4318}` 같은 기본값을 그대로 두면 `application.yml`의 OpenObserve 설정을 덮어쓰므로 반드시 정리하거나 의도적으로 일원화해야 한다.

---

## 3. `OpenTelemetryAppender` (`2.34.0-alpha`) 및 OpenObserve 구조화 로그 사양

### 3.1 콘솔/파일 JSON 인코딩 불필요 (독립 파이프라인)

- `OpenTelemetryAppender` (`io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0:2.34.0-alpha`, `OpenTelemetryAppender.java` L39)는 Logback `UnsynchronizedAppenderBase<ILoggingEvent>`를 직접 상속하며 `Encoder`를 전혀 갖지 않는다.
- 따라서 `logging.structured.format.console: ecs`나 `<appender name="console">` / `<appender name="file">`의 `<encoder><Pattern>`은 콘솔/파일 출력에만 적용되며, OTLP `LogRecord` 생성과는 완전히 독립적이다.
- **결론**: 콘솔과 파일은 사람이 읽기 쉬운 패턴 포맷을 그대로 유지하고(`logging.structured.format.console: ecs` 제거 가능), 구조화 로그는 `OpenTelemetryAppender`가 `ILoggingEvent`에서 직접 OTLP `LogRecord`로 매핑해 OpenObserve에 전송하는 것이 공식 방식이다.

### 3.2 `LoggingEventMapper` → OpenObserve 필드 매핑 및 타입 보존

`LoggingEventMapper.java` (`2.34.0-alpha`)가 생성한 OTLP `LogRecord`가 OpenObserve [`src/core/src/logs/otlp.rs`](https://github.com/openobserve/openobserve/blob/main/src/core/src/logs/otlp.rs) (`build_otlp_log_record` L91–L137, `handle_request` L260–L370)에서 어떻게 저장·인덱싱되는지 대조하면 다음과 같다.

| Logback `ILoggingEvent` / OTel 소스 | `LoggingEventMapper` OTLP 매핑 | OpenObserve 저장 컬럼 및 타입 |
| --- | --- | --- |
| `getInstant()` / `getTimeStamp()` | `time_unix_nano` | `_timestamp` (`i64`, 마이크로초) |
| `getFormattedMessage()` | `LogRecord.body` | `body` (`String`) |
| `getLevel()` | `severity_text` + `severity_number` | `severity` (`INFO` 등), `severity_number` (`i32`) |
| `getLoggerName()` | `InstrumentationScope.name` | `instrumentation_library_name` |
| `Context.current()` | `trace_id`, `span_id` | `trace_id`, `span_id` (유효 Span 존재 시 자동 연결) |
| `getThrowableProxy()` | `builder.setException(throwable)` → `exception.{type,message,stacktrace}` | `exception_type`, `exception_message`, `exception_stacktrace` |
| `OpenTelemetryResource` (`service.name` 등) | `ResourceLogs.resource.attributes` | `service_name` 등 (타입 보존 + 소문자 `snake_case`) |
| MDC (`getMDCPropertyMap()`) | `LogRecord.attributes` (`String`) | 각 MDC 키의 소문자 `snake_case` 최상위 컬럼 |
| SLF4J 2.0 KVP (`getKeyValuePairs()`) | `LogRecord.attributes` (**Boolean/Long/Double/Array/String 타입 보존**) | 각 KVP 키의 소문자 `snake_case` 최상위 컬럼 (**원본 숫자/불리언/배열 타입 유지**, `get_val_with_type_retained`) |
| `captureExperimentalAttributes=true` | `thread.name` (및 `thread.id`) | `thread_name` |
| `captureCodeAttributes=true` | `code.file.path`, `code.function.name`, `code.line.number` (또는 구 semconv) | `code_file_path`, `code_function_name`, `code_line_number` |

- 키 정규화 규칙: [`openobserve/openobserve` `src/config/src/utils/flatten.rs` L213–L238](https://github.com/openobserve/openobserve/blob/main/src/config/src/utils/flatten.rs) — 영소문자·숫자 외 문자(`.`,`-` 등)는 `_`로, 영대문자는 소문자로 정규화되어 SQL(`WHERE service_name = 'kor-converter-bot' AND user_id = ...`)로 바로 필터링·집계할 수 있다.
- 속성 타입 보존: [`openobserve/openobserve` `src/core/src/ingestion/grpc.rs` L90–L100](https://github.com/openobserve/openobserve/blob/main/src/core/src/ingestion/grpc.rs) (`get_val_with_type_retained`).

### 3.3 `opentelemetry-logback-appender-1.0` `2.34.0-alpha` Deprecation 및 권장 XML 설정

`OpenTelemetryAppender.java` (`2.34.0-alpha`) 소스 확인 결과, **기존 `capture*` 설정 다수가 `@Deprecated` 처리되었으며 기동 시 Logback 경고(`addWarn`)를 출력**한다:

| 기존 설정 (`@Deprecated`, 제거 예정) | `2.34.0-alpha` 공식 대체 설정 | 비고 |
| --- | --- | --- |
| `<captureMdcAttributes>*</captureMdcAttributes>` | `<mdcAttributesIncluded>*</mdcAttributesIncluded>` (+ 선택 `<mdcAttributesExcluded>`) | 현재 `runtime/cfg/logback-spring.xml`이 deprecated 요소 사용 중 |
| `<captureKeyValuePairAttributes>true</captureKeyValuePairAttributes>` | `<keyValuePairAttributesIncluded>*</keyValuePairAttributesIncluded>` (+ 선택 `<keyValuePairAttributesExcluded>`) | SLF4J 2.0 `logger.atInfo().addKeyValue(...)` 구조화 필드 전송에 필수 (현재 `logback-spring.xml`에 미설정으로 KVP가 OTLP로 미전송) |
| `<captureLoggerContext>` | `<loggerContextAttributesIncluded>` / `Excluded` | 로거 컨텍스트 정적 속성 |
| `<captureLogstashMarkerAttributes>` / `<captureLogstashStructuredArguments>` | `<logstashMarkerAttributesIncluded>` / `<logstashStructuredArgumentAttributesIncluded>` | Logstash 인코더 미사용 시 불필요 |

유지되는 비-deprecated 옵션:
- `<captureExperimentalAttributes>true</captureExperimentalAttributes>` (`thread.name` 등)
- `<captureCodeAttributes>false</captureCodeAttributes>` (`getCallerData()` 스택 트레이스 생성 비용이 있으므로 상시 활성화 비권장, 디버깅 시에만 선택)
- `<captureMarkerAttribute>true</captureMarkerAttribute>` (`logback.marker`)
- `<captureTemplate>false</captureTemplate>`, `<captureArguments>false</captureArguments>` (원본 메시지 템플릿/인자 분리 필요 시)
- `<numLogsCapturedBeforeOtelInstall>1000</numLogsCapturedBeforeOtelInstall>` (`OpenTelemetryAppender.install(openTelemetry)` 호출 전 부팅 로그 버퍼 크기)

권장 `<appender name="otel">` 예시:

```xml
<appender name="otel" class="io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender">
  <captureExperimentalAttributes>true</captureExperimentalAttributes>
  <captureMarkerAttribute>true</captureMarkerAttribute>
  <mdcAttributesIncluded>*</mdcAttributesIncluded>
  <keyValuePairAttributesIncluded>*</keyValuePairAttributesIncluded>
</appender>
```

---

## 4. 로컬 개발용 OpenObserve Docker Compose 사양

### 4.1 공식 컨테이너 이미지·포트·환경변수

- **공식 OSS 이미지**: `public.ecr.aws/zinclabs/openobserve:latest` (재현성을 위해 버전 태그 고정 권장 예: `public.ecr.aws/zinclabs/openobserve:v1.3.0`)
  - 1차 출처: [`openobserve/openobserve` `README.md` L83–L91](https://github.com/openobserve/openobserve/blob/main/README.md), [`openobserve-docs` `docs/getting-started.md`](https://github.com/openobserve/openobserve-docs/blob/main/docs/getting-started.md)
  - 참고: `o2cr.ai/openobserve/openobserve-enterprise:latest`는 Enterprise 이미지, `latest-simd`는 AVX512/NEON 최적화 태그.
- **포트**:
  - `5080` (`ZO_HTTP_PORT`, 기본 `5080`): Web UI + HTTP API(OTLP/HTTP `/api/<org>/v1/{logs,metrics,traces}`, `/healthz`)
  - `5081` (`ZO_GRPC_PORT`, 기본 `5081`): OTLP/gRPC (HTTP Protobuf 전용 구성 시 노출은 선택)
- **필수 환경변수** (`docs/getting-started.md`, `src/config/src/config/mod.rs`):
  - `ZO_ROOT_USER_EMAIL`: 최초 기동 시 루트 계정 이메일 (예: `root@example.com`)
  - `ZO_ROOT_USER_PASSWORD`: 최초 기동 시 루트 비밀번호 — **8~128자, 소문자·대문자·숫자·특수문자 각 1자 이상 필수**(미충족 시 프로세스 기동 실패). 최초 기동 이후에는 데이터 볼륨에 저장되어 재기동 시 변경되지 않음.
  - `ZO_DATA_DIR`: `/data` (영속 볼륨 마운트 대상; 미지정 시 기본 `./data/openobserve/`)
- **헬스체크**: `GET http://localhost:5080/healthz` (`src/api/http/src/handler/http/router/mod.rs` L1789). 공식 런타임 이미지(`debian:trixie-slim`, [`deploy/build/Dockerfile.amd64`](https://github.com/openobserve/openobserve/blob/main/deploy/build/Dockerfile.amd64))에는 `wget`이 아닌 `curl`이 사전 설치되어 있으므로 `curl -fsS http://localhost:5080/healthz`를 사용한다.

### 4.2 로컬 `docker-compose.monitoring.yml` OTLP 인증 구성

로컬 개발 스택에서는 UI에서 별도 토큰을 수동 발급할 필요 없이, `ZO_ROOT_USER_EMAIL:ZO_ROOT_USER_PASSWORD`의 Base64 값을 `Authorization: Basic <base64>` 헤더로 즉시 사용할 수 있다.

- 예시 자격증명: `root@example.com:Complexpass#123`
- Base64 (`printf '%s' 'root@example.com:Complexpass#123' | base64`): `cm9vdEBleGFtcGxlLmNvbTpDb21wbGV4cGFzcyMxMjM=`

#### Spring Boot `Map` 헤더 환경변수 바인딩 주의사항

- `Authorization` 헤더는 HTTP 대소문자를 구분하지 않으므로 `MANAGEMENT_OPENTELEMETRY_OTLP_HEADERS_AUTHORIZATION`으로도 바인딩되지만, **`stream-name`처럼 하이픈(`-`)이 포함된 헤더 키는 POSIX 환경변수 이름으로 직접 표현할 수 없다**(Spring relaxed binding에서 `STREAM_NAME`을 `Map` 키 `stream-name`으로 변환하지 않음).
- 따라서 `docker-compose.monitoring.yml`과 `application.yml` 연동 시 아래 두 가지 방식 중 하나를 선택한다:
  1. **권장 (`application.yml` 프로퍼티 바인딩 + 커스텀 환경변수)**: `application.yml`(또는 `openobserve` 프로파일)에 `management.opentelemetry.otlp.endpoint`, `management.opentelemetry.otlp.headers.Authorization`, `management.opentelemetry.logging.export.otlp.headers.stream-name`을 명시하고 값만 `${OPENOBSERVE_OTLP_ENDPOINT}` / `${OPENOBSERVE_AUTH_HEADER}` 같은 환경변수로 주입(단, 미연동 시 빈 문자열 함정을 피하려면 프로파일 분리 또는 3개 `*.enabled` 토글과 함께 사용).
  2. **OTel 표준 환경변수 방식 (`OpenTelemetryEnvironmentVariableEnvironmentPostProcessor` 활용)**:
     - `OTEL_EXPORTER_OTLP_ENDPOINT: http://openobserve:5080/api/default`
     - `OTEL_EXPORTER_OTLP_HEADERS: "Authorization=Basic%20cm9vdEBleGFtcGxlLmNvbTpDb21wbGV4cGFzcyMxMjM="`
     - `OTEL_EXPORTER_OTLP_LOGS_HEADERS: "Authorization=Basic%20cm9vdEBleGFtcGxlLmNvbTpDb21wbGV4cGFzcyMxMjM=,stream-name=kor-converter-bot"` (신호별 헤더가 지정되면 공통 `OTEL_EXPORTER_OTLP_HEADERS`를 대체하므로 `Authorization`을 함께 기재해야 함 — `OpenTelemetryEnvironmentVariableEnvironmentPostProcessor.java` L160 `getString(signal, fallback)` 참고)
     - `OTEL_EXPORTER_OTLP_TRACES_HEADERS: "Authorization=Basic%20cm9vdEBleGFtcGxlLmNvbTpDb21wbGV4cGFzcyMxMjM=,stream-name=kor-converter-bot"`
     - `OTEL_METRICS_EXPORTER: otlp` (미연동 기본값에서 `management.otlp.metrics.export.enabled: false`를 둔 경우에도 `addFirst` 우선순위로 활성화됨)

#### 참고 `docker-compose.monitoring.yml` 예시 (방식 1 기준)

```yaml
services:
  openobserve:
    image: public.ecr.aws/zinclabs/openobserve:latest
    container_name: kor-converter-openobserve
    ports:
      - "5080:5080"
      - "5081:5081"
    volumes:
      - openobserve_data:/data
    networks:
      - converter_backend
    environment:
      ZO_DATA_DIR: /data
      ZO_ROOT_USER_EMAIL: ${ZO_ROOT_USER_EMAIL:-root@example.com}
      ZO_ROOT_USER_PASSWORD: ${ZO_ROOT_USER_PASSWORD:-Complexpass#123}
    healthcheck:
      test: ["CMD-SHELL", "curl -fsS http://localhost:5080/healthz || exit 1"]
      interval: 15s
      timeout: 5s
      retries: 5
      start_period: 15s

  bot:
    environment:
      # application.yml의 프로퍼티/토글 설계에 맞춰 주입 (예시)
      MANAGEMENT_OPENTELEMETRY_OTLP_ENDPOINT: http://openobserve:5080/api/default
      MANAGEMENT_OPENTELEMETRY_OTLP_HEADERS_AUTHORIZATION: "Basic ${OPENOBSERVE_BASIC_AUTH:-cm9vdEBleGFtcGxlLmNvbTpDb21wbGV4cGFzcyMxMjM=}"
      MANAGEMENT_OTLP_METRICS_EXPORT_ENABLED: "true"
      MANAGEMENT_TRACING_EXPORT_OTLP_ENABLED: "true"
      MANAGEMENT_LOGGING_EXPORT_OTLP_ENABLED: "true"
    depends_on:
      openobserve:
        condition: service_healthy

volumes:
  openobserve_data:

networks:
  converter_backend:
    external: true
```

---

## 5. 1차 출처 목록

### OpenObserve (Rust 소스 및 공식 문서)
- HTTP 라우터 (`/api/{org_id}/v1/{logs,metrics,traces}`, `/healthz`, `RequestDecompressionLayer`): https://github.com/openobserve/openobserve/blob/main/src/api/http/src/handler/http/router/mod.rs
- 수집 라우트 테이블: https://github.com/openobserve/openobserve/blob/main/src/common/src/meta/ingestion_routes.rs
- HTTP OTLP Logs 핸들러: https://github.com/openobserve/openobserve/blob/main/src/api/ingest/src/request/logs/ingest.rs
- HTTP OTLP Metrics 핸들러: https://github.com/openobserve/openobserve/blob/main/src/api/ingest/src/request/metrics/ingest.rs
- HTTP OTLP Traces 핸들러: https://github.com/openobserve/openobserve/blob/main/src/api/search/src/traces/mod.rs
- gRPC OTLP 인증 및 핸들러: https://github.com/openobserve/openobserve/blob/main/src/api/grpc/src/handler/grpc/auth/mod.rs, https://github.com/openobserve/openobserve/blob/main/src/api/grpc/src/handler/grpc/request/logs.rs, https://github.com/openobserve/openobserve/blob/main/src/api/grpc/src/handler/grpc/request/traces.rs
- OTLP Logs 구조화·필드 매핑: https://github.com/openobserve/openobserve/blob/main/src/core/src/logs/otlp.rs, https://github.com/openobserve/openobserve/blob/main/src/core/src/ingestion/grpc.rs, https://github.com/openobserve/openobserve/blob/main/src/config/src/utils/flatten.rs
- OTLP Metrics 처리 및 Aggregation Temporality: https://github.com/openobserve/openobserve/blob/main/src/core/src/metrics/otlp.rs
- 환경변수 기본값 (`ZO_HTTP_PORT`, `ZO_GRPC_PORT`, `ZO_DATA_DIR`, `ZO_ROOT_USER_*`, `ZO_GRPC_*_HEADER_KEY`): https://github.com/openobserve/openobserve/blob/main/src/config/src/config/mod.rs
- 공식 README & 문서: https://github.com/openobserve/openobserve/blob/main/README.md, https://github.com/openobserve/openobserve-docs/blob/main/docs/getting-started.md, https://github.com/openobserve/openobserve-docs/blob/main/docs/ingestion/logs/otlp.md

### Spring Boot `4.2.1`, Micrometer `1.18.1`, OpenTelemetry Logback Appender `2.34.0-alpha` (Gradle 아티팩트 소스 및 메타데이터)
- `org.springframework.boot:spring-boot-dependencies:4.2.1` (`spring-boot-dependencies-4.2.1.pom`)
- `org.springframework.boot:spring-boot-opentelemetry:4.2.1`:
  - `META-INF/spring-configuration-metadata.json`
  - `org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetryProperties`
  - `org.springframework.boot.opentelemetry.autoconfigure.OtlpProperties`
  - `org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetryResourceAttributes`
  - `org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetryEnvironmentVariableEnvironmentPostProcessor`
  - `org.springframework.boot.opentelemetry.autoconfigure.W3CHeaderParser`
  - `org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetrySdkAutoConfiguration`
  - `org.springframework.boot.opentelemetry.autoconfigure.logging.OnEnabledLoggingExportCondition`
  - `org.springframework.boot.opentelemetry.autoconfigure.logging.OpenTelemetryLoggingAutoConfiguration`
  - `org.springframework.boot.opentelemetry.autoconfigure.logging.OpenTelemetryLoggingProperties`
  - `org.springframework.boot.opentelemetry.autoconfigure.logging.otlp.{OtlpLoggingAutoConfiguration,OtlpLoggingConfigurations,OtlpLoggingProperties,Transport}`
- `org.springframework.boot:spring-boot-micrometer-metrics:4.2.1`:
  - `META-INF/spring-configuration-metadata.json`
  - `org.springframework.boot.micrometer.metrics.autoconfigure.export.OnMetricsExportEnabledCondition`
  - `org.springframework.boot.micrometer.metrics.autoconfigure.export.properties.{PushRegistryProperties,StepRegistryProperties}`
  - `org.springframework.boot.micrometer.metrics.autoconfigure.export.otlp.{OtlpMetricsExportAutoConfiguration,OtlpMetricsProperties,OtlpMetricsPropertiesConfigAdapter,JdkClientHttpSender}`
- `org.springframework.boot:spring-boot-micrometer-tracing:4.2.1`:
  - `org.springframework.boot.micrometer.tracing.autoconfigure.OnEnabledTracingExportCondition`
- `org.springframework.boot:spring-boot-micrometer-tracing-opentelemetry:4.2.1`:
  - `META-INF/spring-configuration-metadata.json`
  - `org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.otlp.{OtlpTracingAutoConfiguration,OtlpTracingConfigurations,OtlpTracingProperties,Transport}`
- `org.springframework.boot:spring-boot-autoconfigure:4.2.1`:
  - `org.springframework.boot.autoconfigure.condition.OnPropertyCondition`
- `io.micrometer:micrometer-registry-otlp:1.18.1`:
  - `io.micrometer.registry.otlp.{OtlpConfig,OtlpHttpMetricsSender,OtlpMeterRegistry}`
- `io.opentelemetry.instrumentation:opentelemetry-logback-appender-1.0:2.34.0-alpha`:
  - `io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender`
  - `io.opentelemetry.instrumentation.logback.appender.v1_0.internal.LoggingEventMapper`
