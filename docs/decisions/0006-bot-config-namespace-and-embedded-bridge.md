# ADR-0006: `bot.*` / `BOT_*` 설정 네임스페이스·내장 플레이스홀더 브리지·로컬/운영 설정 계층

## Status
Accepted

## Context
기존 KorConverterBot은 애플리케이션 설정(`runtime/cfg/application.yml`)과 로깅 설정(`runtime/cfg/logback-spring.xml`)을
실행 아티팩트 외부에 분리해 두고, Jib 컨테이너 이미지가 JVM 플래그(`-Dspring.config.location`, `-Dlogging.config`)로
외부 경로를 강제하는 구조였다. 이로 인해 컨테이너 이미지 단독 기동이 불가능하고, 호스트 볼륨 마운트 없이는 실행할 수 없었다.

환경변수 계약 역시 `DB_HOST`·`DB_PORT`·`DB_NAME`·`DB_USER_NAME`·`DB_PASSWORD`, `DISCORD_BOT_TOKEN`,
`OTEL_EXPORTER_OTLP_ENDPOINT`, `OTEL_SAMPLING_PROBABILITY` 등으로 접두사와 단위가 흩어져 있었다.
특히 DB 접속 정보가 5개 변수로 파편화되어 JDBC URL 쿼리 파라미터나 SSL 옵션을 자연스럽게 전달하기 어려웠고,
`BotProperties`는 `@NotNull`만 선언해 빈 문자열이나 공백 문자열 토큰이 기동 시점에 차단되지 않았다.
또한 클래스패스에 의존성이 없는 `prometheus` Actuator 엔드포인트가 노출 목록에 남아 항상 404를 반환했고,
OTLP 미연동 기본 환경에서도 메트릭 익스포터가 `localhost:4318`로 폴백하며 연결 실패 로그를 남겼다.

설정 체계 개편을 위해 검토한 대안은 다음과 같다.

1. **`@Bean @Primary` 또는 `ConnectionDetails` 기반 프로퍼티 빈 재등록**:
   `bot.*` 프로퍼티를 Java `@ConfigurationProperties`로 바인딩한 뒤 Spring 인프라 빈을 재등록하는 방식이다.
   그러나 `OtlpEndpointCondition`, `OnMetricsExportEnabledCondition`, `LoggingApplicationListener`처럼
   빈 생성 이전에 원시 `Environment`를 직접 조회하는 자동구성·로깅 계층을 커버할 수 없어 기각했다.
2. **`EnvironmentPostProcessor` 커스텀 매핑 계층**:
   기동 초기에 `bot.*`를 Spring 표준 키로 복사하는 방식은 모든 계층을 커버할 수 있지만,
   별도 Java 매핑 클래스와 `META-INF/spring.factories` 유지비가 발생한다.
   Spring Boot 내부 `.env` 자동 로딩을 채택하지 않고 `bot.otlp.enabled` 명시 스위치를 두면
   플레이스홀더 브리지의 두 함정(`.env` relaxed binding 불일치, OTLP 빈 엔드포인트 크래시 및 `localhost:4318` 폴백)이
   모두 해소되므로 불필요한 Java 계층을 추가하지 않기로 하고 기각했다.
3. **Spring Boot `spring.config.import` 기반 `.env` 자동 로딩**:
   앱이 직접 `.env` 파일을 읽게 하면 운영(Docker Compose / OS 환경변수)과 로컬 실행 사이의 바인딩 규칙이
   이원화되고, `.env` 키 명명과 relaxed binding 차이로 혼선이 커진다.
   운영은 컨테이너/셸의 OS 환경변수 주입으로, 로컬은 Spring 표준 외부 `./config/application.yml`로 역할을 분리하는 편이
   명확하므로 기각했다.
4. **레거시 환경변수(`DB_*`, `DISCORD_BOT_TOKEN`, `OTEL_*`) 하위 호환 별칭 유지**:
   과도기 이중 바인딩은 우선순위 충돌과 문서·운영 혼선을 영구히 남기므로 채택하지 않고 전면 폐기(Clean Break)를 선택했다.
5. **`:boot` 내장 `application.yml` 플레이스홀더 브리지 + 내장 `logback-spring.xml` `<springProperty>` (채택)**:
   `Bot*Properties` 같은 별도 Java 프로퍼티 매핑 클래스 없이 내장 `application.yml` 단독으로 Spring 표준 키와 Logback 속성을
   연결하고, Spring Boot 표준 키는 고급 오버라이드(escape hatch)로 그대로 열어 둔다.
   단, Spring Boot `@ConfigurationProperties` `Binder`가 미치환 `${bot.datasource.*}`를 리터럴 문자열로 바인딩하는
   특성을 보완하기 위해 `:configuration` 모듈에 `DatasourcePropertyGuardAutoConfiguration`(`BeanFactoryPostProcessor`)을
   유일한 fail-fast 플레이스홀더 가드로 둔다.

## Decision

### 1. 단일 `bot.*` / `BOT_*` 5축 운영 설정 네임스페이스 및 Clean Break
외부에서 제어하는 핵심 운영 설정은 단일 `bot.*`(OS 환경변수 `BOT_*`) 5축으로 통일하고,
기존 레거시 환경변수(`DB_*`, `DISCORD_BOT_TOKEN`, `OTEL_*`)는 하위 호환 별칭 없이 제거한다.

| YAML 프로퍼티 | OS 환경변수 | 기본값 | 브리지/소비 대상 및 제약 |
|---|---|---|---|
| `bot.token` | `BOT_TOKEN` | 없음(fail-fast) | `:adapter-bot` `BotProperties` 직접 바인딩, `@NotBlank` 검증(내장 `application.yml`에 `bot:` 블록 미선언) |
| `bot.datasource.url` | `BOT_DATASOURCE_URL` | 없음(fail-fast) | `spring.datasource.url` 브리지 |
| `bot.datasource.username` | `BOT_DATASOURCE_USERNAME` | 없음(fail-fast) | `spring.datasource.username` 브리지 |
| `bot.datasource.password` | `BOT_DATASOURCE_PASSWORD` | 없음(fail-fast) | `spring.datasource.password` 브리지 |
| `bot.otlp.enabled` | `BOT_OTLP_ENABLED` | `false` | 3시그널 OTLP 익스포터 토글 + 내장 Logback `otel` 앱펜더 조건 연동 |
| `bot.otlp.endpoint` | `BOT_OTLP_ENDPOINT` | 없음 | `management.opentelemetry.otlp.endpoint` 브리지(`enabled=true` 시 미설정이면 기동 fail-fast) |
| `bot.otlp.auth-header` | `BOT_OTLP_AUTH_HEADER` | 없음 | `management.opentelemetry.otlp.headers.Authorization` 및 `management.otlp.metrics.export.headers.Authorization` 브리지(Micrometer `OtlpMetricsPropertiesConfigAdapter`의 `OTEL_EXPORTER_OTLP_*_HEADERS` 폴백 차단 겸용) |
| `bot.otlp.stream-name` | `BOT_OTLP_STREAM_NAME` | `kor-converter-bot` | Logs·Traces `headers.stream-name` 브리지(Metrics 미첨부) |
| `bot.tracing.sampling-probability` | `BOT_TRACING_SAMPLING_PROBABILITY` | `1.0` | `management.tracing.sampling.probability` 브리지 |
| `bot.logging.console.enabled` | `BOT_LOGGING_CONSOLE_ENABLED` | `true` | 내장 Logback `console` 앱펜더 on/off |
| `bot.logging.file.enabled` | `BOT_LOGGING_FILE_ENABLED` | `false` | 내장 Logback `file` 앱펜더 on/off(`false` 시 디렉터리·빈 파일 미생성) |
| `bot.logging.file.dir` | `BOT_LOGGING_FILE_DIR` | `log` | 활성 파일·롤링 아카이브 기준 디렉터리 |
| `bot.logging.file.max-file-size` | `BOT_LOGGING_FILE_MAX_FILE_SIZE` | `50MB` | 단일 로그 파일 최대 크기 |
| `bot.logging.file.total-size-cap` | `BOT_LOGGING_FILE_TOTAL_SIZE_CAP` | `1GB` | 롤링 아카이브 총 용량 상한 |
| `bot.logging.file.max-history` | `BOT_LOGGING_FILE_MAX_HISTORY` | `30` | 아카이브 보관 일수(`>= 1`) |

- `:adapter-bot`의 `BotProperties`는 `@NotNull`을 `@NotBlank`로 강화해 `null`·빈 문자열·공백 토큰을 기동 시점에 차단한다.
- `:configuration`의 `DatasourcePropertyGuardAutoConfiguration`(`BeanFactoryPostProcessor`)은 `DataSource` 빈 초기화 이전에
  `Environment#getProperty`로 `spring.datasource.{url,username,password}` 플레이스홀더 치환을 강제한다.
  `application.yml`이 유일한 `bot.*` → `spring.*` 매핑 계층이며 `Bot*Properties` 같은 Java 매핑 클래스는 두지 않되,
  `@ConfigurationProperties` `Binder`가 미치환 `${bot.datasource.*}`를 리터럴 문자열로 바인딩해 fail-fast를 우회하는
  경로만 이 가드로 차단한다.
- 세부 인프라 옵션(`server.port`, `management.server.port`, `spring.datasource.hikari.*`, `spring.flyway.*`,
  `logging.level.*`, `management.otlp.metrics.export.step`, `management.opentelemetry.resource-attributes.*`,
  `management.opentelemetry.enabled` 등)은 `bot.*`로 복제하지 않고 Spring Boot 표준 키 직접 오버라이드(escape hatch)로 유지한다.

### 2. `:boot` 내장 설정 및 단일 기본값 출처(Single Source of Default)
- `korConverter/boot/src/main/resources/application.yml`에 Spring Boot 기본값과 다른 내부 고정값만 유지한다:
  - `spring.application.name: kor-converter-bot`
  - `spring.flyway.{baseline-on-migrate: true, baseline-version: 2, baseline-description: "legacy JPA schema snapshot"}`
  - `management.server.port: 8081`
  - `management.endpoints.web.exposure.include: health, info, metrics` (`prometheus` 제거)
  - `management.endpoint.health.show-details: when-authorized`
- 중복 Boot 기본값(`spring.datasource.driver-class-name`, `spring.flyway.enabled`, `spring.flyway.locations`,
  `server.port`)과 `logging.structured.format.console: ecs`는 제거한다.
- 기본 OTLP 익스포터 3종(`management.otlp.metrics.export.enabled`, `management.tracing.export.otlp.enabled`,
  `management.logging.export.otlp.enabled`)은 `${bot.otlp.enabled:false}`로 바인딩해 미연동 환경의 `localhost:4318` 폴백을 차단한다.
- 모든 옵션의 기본값 출처는 단 한 곳으로 고정한다:
  - 필수 접속·시크릿(`bot.token`, `bot.datasource.*`): 기본값 없음(미설정 시 fail-fast).
  - 브리지 옵션(`bot.otlp.*`, `bot.tracing.*`): 내장 `application.yml` 플레이스홀더 기본값 한 곳.
  - 로깅 옵션(`bot.logging.*`): 내장 `logback-spring.xml` `<springProperty defaultValue="..."/>` 한 곳.

### 3. 로컬/운영 설정 계층 및 시크릿 보호
- 설정 우선순위는 Spring Boot 표준 계층을 그대로 따른다:
  `OS 환경변수 > ./config/application.yml > ./application.yml > classpath:/application.yml`.
- **운영/컨테이너**: Spring Boot 내부 `.env` 자동 로딩을 쓰지 않고, Docker Compose(`env_file` `required: false`) 또는 셸이
  `.env`를 OS 환경변수로 주입한다. 외부 설정·로그 볼륨 마운트를 기본 제거해 무상태(stateless) 기동을 기본으로 한다.
- **로컬 개발**: 레포 루트 기준 `./config/application.yml`을 두고 `:boot:bootRun`의 작업 디렉터리를 루트 프로젝트 디렉터리로 고정한다.
  `:boot:test`는 기본 모듈 작업 디렉터리를 유지해 개발자 로컬 설정이 자동 테스트에 유입되지 않도록 격리한다.
- **시크릿 보호**: `.gitignore`에 `**/.env`와 `/config/application*.{yml,yaml,properties}`를 등록해 시크릿 커밋을 차단하되,
  기존 `config/checkstyle/checkstyle.xml`은 추적 상태를 유지한다. 별도 예시 템플릿 파일(`.env.example`, `config/application.example.yml`)은 생성하지 않는다.

## Consequences
- Pro: 외부 설정 파일·호스트 볼륨·Jib JVM 플래그 없이 컨테이너 이미지와 필수 `BOT_*` 환경변수만으로 무상태 기동이 가능하다.
- Pro: `Bot*Properties` 같은 Java 매핑 클래스나 `spring.factories` 없이 내장 `application.yml`과 Logback `<springProperty>`만으로 전 계층을 일관되게 브리지한다(`:configuration`의 `DatasourcePropertyGuardAutoConfiguration`은 `bot.datasource.*` 미치환 리터럴 바인딩을 막는 최소 fail-fast 가드 역할만 수행).
- Pro: 필수 시크릿(`BOT_TOKEN`, `BOT_DATASOURCE_*`) 누락 및 공백 토큰이 기동 시점에 즉시 차단되고, 기본 기동 시 OTLP `localhost:4318` 오류 로그가 사라진다.
- Pro: Spring Boot 표준 키가 그대로 escape hatch로 동작해 고급 인프라 튜닝 요구를 `bot.*` 비대화 없이 수용한다.
- Con: 레거시 환경변수(`DB_*`, `DISCORD_BOT_TOKEN`, `OTEL_*`)와 호환되지 않으므로 운영 배포 전환 시 `.env` 변수명 일괄 교체가 필요하다.
- Con: 플레이스홀더 브리지 특성상 `spring.datasource.*`를 직접 오버라이드하면 `bot.datasource.*`가 무시되며, 이는 의도된 escape hatch 동작으로 문서화한다.
