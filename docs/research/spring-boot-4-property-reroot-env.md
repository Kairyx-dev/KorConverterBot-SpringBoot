# Spring Boot 4.2.1 프로퍼티 빈 루트(`bot.*`) 재바인딩 및 `.env` 로딩 메커니즘 조사

- **연관 이슈**: [Kairyx-dev/KorConverterBot-SpringBoot#121](https://github.com/Kairyx-dev/KorConverterBot-SpringBoot/issues/121) (Map #119 / Ticket-2)
- **조사 기준 버전**: Spring Boot `4.2.1` (Spring Framework `7.1.1`), 프로젝트 `gradle/libs.versions.toml` 기준
- **근거 소스**: 로컬 Gradle 캐시의 Spring Boot `4.2.1` 공식 소스 JAR(`*-4.2.1-sources.jar`) 및 `spring-core-7.1.1-sources.jar`, Spring Boot 공식 레퍼런스 문서(`docs.spring.io/spring-boot/reference/`)

---

## 핵심 요약 (TL;DR)

1. **프로퍼티 빈 등록 위치에서 루트를 변경하는 방식(`@Bean @Primary @ConfigurationProperties("bot.*")`)은 단독으로 성립하지 않는다.**
   - `ConfigurationPropertiesBean.findAnnotation()`이 `@Bean` 팩토리 메서드의 `@ConfigurationProperties`를 클래스 어노테이션보다 우선 적용하므로 바인딩 자체는 동작하지만, Spring Boot 자동설정의 `@ConditionalOnProperty`·`OtlpEndpointCondition`·`OnMetricsExportEnabledCondition`·`OnEnabledTracingExportCondition`·`OnEnabledLoggingExportCondition`·`EmbeddedDatabaseCondition`·`FlywayDataSourceCondition`과 `LoggingApplicationListener`는 **빈 생성 전 `Environment` 원시 키를 직접 조회**한다.
   - 특히 OTLP 트레이싱·로깅은 `management.opentelemetry.{tracing,logging}.export.otlp.endpoint` 또는 `management.opentelemetry.otlp.endpoint`가 `Environment`에 없으면 `OtlpEndpointCondition`이 불일치해 Exporter 빈 자체가 생성되지 않으며, `logging.*`는 `ApplicationContext` 기동 전(`LoggingApplicationListener`, `HIGHEST_PRECEDENCE + 20`)에 소비되어 빈 방식으로 재루팅 자체가 불가능하다.
   - `JdbcConnectionDetails` / `Otlp*ConnectionDetails` 빈 교체도 연결 URL·인증서 범위만 덮고, `enabled`·`transport`·`headers`·`compression`·`sampling.probability`·`hikari.*`·`flyway.*`·`logging.*`는 해결하지 못한다.
2. **`EnvironmentPostProcessor`(Spring Boot 4.0+ 패키지: `org.springframework.boot.EnvironmentPostProcessor`)로 `bot.*`를 Spring 표준 키로 투영하는 방식이 유일하게 전 계층(`logging.*`, `@ConditionalOnProperty`, `@ConfigurationProperties`, `ConnectionDetails`)을 누락 없이 포괄한다.**
   - `META-INF/spring.factories` 등록은 Spring Boot `4.2.1`에서도 그대로 지원된다(`SpringFactoriesEnvironmentPostProcessorsFactory`).
   - `ConfigDataEnvironmentPostProcessor.ORDER`(`HIGHEST_PRECEDENCE + 10`) 직후, `LoggingApplicationListener.DEFAULT_ORDER`(`HIGHEST_PRECEDENCE + 20`) 직전에 실행되므로 로깅·조건 평가·자동설정 빈 모두에 일관되게 반영된다.
   - **결정적 장점**: `.env`의 `BOT_DB_HOST` 키 불일치(아래 4번)와 OTLP 빈 문자열 크래시(아래 3번)를 코드 한 곳에서 깔끔히 제거할 수 있다.
3. **내장 `classpath:/application.yml` 플레이스홀더 포워딩은 가장 단순하지만 두 가지 치명적 함정이 존재한다.**
   - **함정 A (`.env` vs `${bot.db.host}`)**: `optional:file:.env[.properties]`는 `OriginTrackedMapPropertySource`로 로드되어 `DefaultPropertyMapper`(`_` 제거, `.` 구분)를 탄다. `.env`에 `BOT_DB_HOST=localhost`를 쓰면 `${bot.db.host}`와 `@ConfigurationProperties("bot.db")` 모두 매칭 실패한다(`botdbhost`로 정규화됨). `${BOT_DB_HOST}` 형태를 쓰거나 `EnvironmentPostProcessor`에서 정규화해야 한다.
   - **함정 B (OTLP 빈 기본값 크래시)**: `management.opentelemetry.otlp.endpoint: ${BOT_OTLP_ENDPOINT:}`처럼 빈 문자열 기본값을 두면 `@ConditionalOnProperty`가 `"" != "false"`로 **매치**되어 `OtlpProperties.resolveEndpoint()`가 `"/v1/traces"`를 생성하고 기동 시 크래시한다.
   - 참고로 Spring Boot `4.2.0+`에서 도입된 공통 OTLP 프로퍼티 `management.opentelemetry.otlp.{endpoint,headers,compression}`(`OtlpProperties`)을 쓰면 기존 `runtime/cfg/application.yml`의 3중 엔드포인트 설정을 1개로 축약할 수 있다.
4. **`.env` 및 `./config/application.yml` 경로·우선순위 정합성**
   - `spring.config.import: optional:file:.env[.properties][encoding=UTF-8]`을 내장 `classpath:/application.yml`에 둘 때의 정확한 우선순위는 **OS 환경변수 > `./config/application.yml` > `./application.yml` > `.env` > `classpath:/application.yml`**이다.
   - `OriginTrackedPropertiesLoader`는 표준 dotenv 파서가 아니라 Java `.properties` 파서이므로 따옴표 미제거, `export ` 미지원, 인라인 `#` 주석 미제거, 기본 `ISO-8859-1` 인코딩 제약이 있다.
   - 이 레포는 `:boot`의 `projectDir`이 `korConverter/boot`이고, Jib은 `-Dspring.config.location=file:./cfg/application.yml`(기본 검색 경로를 대체함!)을 고정하며, 레포 루트 `./config/`에는 이미 `config/checkstyle/`이 존재하므로 실행 방식 3종(`:boot:bootRun`, `java -jar`, Jib 컨테이너) 간 작업 디렉터리 및 `spring.config.location` 정합성을 반드시 맞춰야 한다.

---

## 1. 방식 A: 프로퍼티 빈 등록 위치에서 루트 변경 (`@Bean @Primary @ConfigurationProperties("bot.*")` & `ConnectionDetails`)

### 1.1 `@Bean @Primary @ConfigurationProperties("bot.*")`로 Spring Boot 프로퍼티 빈을 재등록할 때 실제로 일어나는 일

Spring Boot `4.2.1`의 `ConfigurationPropertiesBean.findAnnotation()`(`spring-boot:4.2.1`, `org.springframework.boot.context.properties.ConfigurationPropertiesBean`)은 `@ConfigurationProperties` 어노테이션을 찾을 때 **`@Bean` 팩토리 메서드 → 클래스 → AOP 타깃 클래스** 순서로 조회한다. 따라서 아래와 같이 `@Bean` 메서드에 새 prefix를 선언하면 해당 빈 인스턴스 자체는 `bot.db.*`로 바인딩된다.

```java
@Bean
@Primary
@ConfigurationProperties(prefix = "bot.db")
DataSourceProperties botDataSourceProperties() {
    return new DataSourceProperties();
}
```

그러나 Spring Boot `4.2.1` 자동설정 소스 코드를 추적하면 다음의 **구조적 충돌 및 우회 지점**이 발생한다.

| 대상 자동설정 / 컴포넌트 (Spring Boot `4.2.1` 소스 기준) | 원시 `Environment` 직접 참조 또는 고정 prefix 지점 | 프로퍼티 빈 재루팅 시 결과 |
|---|---|---|
| `ConfigurationPropertiesBeanRegistrar` (`spring-boot`) | `@EnableConfigurationProperties(DataSourceProperties.class)`가 `spring.datasource-org.springframework.boot.jdbc.autoconfigure.DataSourceProperties` 이름의 빈을 무조건 별도 등록 | 같은 타입 빈이 2개 생성됨(`@Primary` 없으면 `NoUniqueBeanDefinitionException`, 있어도 미사용 `spring.datasource` 빈이 바인딩·초기화됨) |
| `DataSourceAutoConfiguration` (`spring-boot-jdbc`) | `EmbeddedDatabaseCondition`이 `environment.getProperty("spring.datasource.url")` 직접 검사; `PooledDataSourceCondition.ExplicitType`이 `@ConditionalOnProperty("spring.datasource.type")` 검사 | `bot.db.url`·`bot.db.type`을 조건 평가가 보지 못함 (`H2` 등 내장 DB 클래스패스 존재 시 오동작 위험) |
| `DataSourceConfiguration.Hikari` (`spring-boot-jdbc`) | `HikariDataSource` `@Bean` 메서드 자체에 `@ConfigurationProperties("spring.datasource.hikari")` 부착 및 `environment.getProperty("spring.datasource.hikari.data-source-class-name")` 직접 조회 | `DataSourceProperties`를 재루팅해도 Hikari 풀 설정(`maximum-pool-size` 등)은 `bot.db.hikari.*`로 바인딩되지 않음 |
| `FlywayAutoConfiguration` (`spring-boot-flyway`) | `@ConditionalOnBooleanProperty(name = "spring.flyway.enabled", matchIfMissing = true)`, `FlywayDataSourceCondition`의 `@ConditionalOnProperty("spring.flyway.url")` | `bot.flyway.enabled=false`를 줘도 `FlywayAutoConfiguration` 조건 평가에 반영되지 않아 Flyway가 그대로 실행됨 |
| `OtlpTracingConfigurations` (`spring-boot-micrometer-tracing-opentelemetry`) | `ConnectionDetails` 빈의 `@Conditional(OtlpEndpointCondition.class)`가 `@ConditionalOnProperty("management.opentelemetry.tracing.export.otlp.endpoint")` 또는 `@ConditionalOnProperty("management.opentelemetry.otlp.endpoint")`를 **원시 `Environment`에서 직접 평가**. `Exporters`는 `@ConditionalOnBean(OtlpTracingConnectionDetails.class)`, `@ConditionalOnEnabledTracingExport("otlp")` (`management.tracing.export.{otlp.,}enabled`), `@ConditionalOnProperty("management.opentelemetry.tracing.export.otlp.transport")`에 의존 | **`@Bean @Primary @ConfigurationProperties("bot.otlp") OtlpProperties` 또는 `OtlpTracingProperties`만 등록하면 `OtlpEndpointCondition`이 불일치하여 `OtlpTracingConnectionDetails`와 `OtlpHttpSpanExporter`가 아예 생성되지 않음 (완전 누락)** |
| `OtlpLoggingConfigurations` (`spring-boot-opentelemetry`) | `ConnectionDetails` 빈의 `OtlpEndpointCondition`이 `management.opentelemetry.logging.export.otlp.endpoint` 또는 `management.opentelemetry.otlp.endpoint` 검사. `Exporters`는 `@ConditionalOnBean(OtlpLoggingConnectionDetails.class)`, `@ConditionalOnEnabledLoggingExport("otlp")` (`management.logging.export.{otlp.,}enabled`), `@ConditionalOnProperty("management.opentelemetry.logging.export.otlp.transport")` 검사 | **트레이싱과 동일하게 `OtlpHttpLogRecordExporter`가 아예 생성되지 않음 (완전 누락)** |
| `OtlpMetricsExportAutoConfiguration` (`spring-boot-micrometer-metrics`) | `@ConditionalOnEnabledMetricsExport("otlp")` → `OnMetricsExportEnabledCondition`이 `management.otlp.metrics.export.enabled` / `management.defaults.metrics.export.enabled`를 `Environment`에서 직접 평가. `OtlpMetricsPropertiesConfigAdapter.resourceAttributes()`가 `OpenTelemetryResourceAttributes`에 `Environment`를 직접 전달(`spring.application.name` 등 조회) | `bot.otlp.metrics.enabled=false`가 무시되어 메트릭 export가 계속 시도됨(기본값 `http://localhost:4318/v1/metrics`로 주기적 실패 로그 발생) |
| `LoggingApplicationListener` (`spring-boot`) | `DEFAULT_ORDER = Ordered.HIGHEST_PRECEDENCE + 20`. `ApplicationEnvironmentPreparedEvent` 단계(즉, **`ApplicationContext` refresh 및 빈 등록 이전**)에서 `logging.config`, `logging.level.*`, `logging.structured.format.console`, `logging.file.*`를 `Environment`에서 직접 바인딩 | **프로퍼티 빈 방식으로는 `logging.*`를 원천적으로 제어 불가** |
| `IgnoreUserE2ETest` 등 테스트의 `@DynamicPropertySource` | `IgnoreUserE2ETest`가 `spring.datasource.{url,username,password}`를 동적 주입 | `@Primary @ConfigurationProperties("bot.db") DataSourceProperties`가 주입되면 테스트가 넣은 `spring.datasource.*`가 무시되어 Testcontainers 통합 테스트가 깨짐 |

> **핵심 원인**: `OnPropertyCondition`(`spring-boot-autoconfigure:4.2.1`)은 `ConfigurationClassPostProcessor` 단계에서 `ConditionContext.getEnvironment()`를 직접 조회한다. `@ConfigurationProperties` 빈의 바인딩(`ConfigurationPropertiesBindingPostProcessor`)보다 **앞선 생명주기 단계**이므로, 빈의 prefix를 바꾸는 것만으로는 조건부 자동설정(`@ConditionalOnProperty`)과 조기 리스너(`LoggingApplicationListener`)에 영향을 줄 수 없다.

### 1.2 Spring Boot `4.2.1`의 `ConnectionDetails` 빈으로 대체할 수 있는가?

Spring Boot `4.2.1`은 DB와 OTLP 3종 시그널 모두에 공식 `ConnectionDetails` SPI(`@ConditionalOnMissingBean`)를 제공한다.

- `org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails` (`DataSourceAutoConfiguration.PooledDataSourceConfiguration`의 `@ConditionalOnMissingBean(JdbcConnectionDetails.class)`)
- `org.springframework.boot.micrometer.metrics.autoconfigure.export.otlp.OtlpMetricsConnectionDetails` (`OtlpMetricsExportAutoConfiguration`)
- `org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.otlp.OtlpTracingConnectionDetails` (`OtlpTracingConfigurations.ConnectionDetails`)
- `org.springframework.boot.opentelemetry.autoconfigure.logging.otlp.OtlpLoggingConnectionDetails` (`OtlpLoggingConfigurations.ConnectionDetails`)

`ConnectionDetails` 빈을 사용자 `@AutoConfiguration`에서 직접 등록하면:
- **동작하는 범위**:
  - `JdbcConnectionDetails` 구현 빈을 등록하면 `HikariJdbcConnectionDetailsBeanPostProcessor`가 `HikariDataSource`에 JDBC URL·계정·드라이버를 적용하고, `FlywayAutoConfiguration`의 `FlywayDataSourceCondition`도 `JdbcConnectionDetails` 빈 존재를 감지해 자동 동작한다.
  - `OtlpTracingConnectionDetails` / `OtlpLoggingConnectionDetails` 빈을 직접 등록하면 `OtlpEndpointCondition`이 걸린 기본 `PropertiesOtlp*ConnectionDetails` 빈을 대체하면서 `Exporters`의 `@ConditionalOnBean(Otlp*ConnectionDetails.class)` 조건을 충족시킬 수 있다.
- **여전히 불가능하거나 충돌하는 범위**:
  1. `Otlp*ConnectionDetails` 인터페이스는 `getUrl(...)`과 `getSslBundle()`만 노출한다. **활성화 토글(`enabled`), 전송 프로토콜(`transport`), 인증 헤더(`headers`), 압축(`compression`), 타임아웃(`timeout`), 샘플링 확률(`management.tracing.sampling.probability`, `TracingProperties`)**은 `ConnectionDetails`로 전달할 수 없다.
  2. `OtlpMetricsExportAutoConfiguration`, `OtlpTracingConfigurations.Exporters`, `OtlpLoggingConfigurations.Exporters`의 `@ConditionalOnEnabled*Export("otlp")`는 여전히 `Environment`의 `management.*` 키를 직접 본다.
  3. `logging.*`, `server.port`, `management.server.port`, `spring.datasource.hikari.*`, `spring.flyway.*`에는 `ConnectionDetails` 대응 개념 자체가 없다.
  4. `IgnoreUserE2ETest`의 `@DynamicPropertySource("spring.datasource.url", ...)`이나 Spring Boot `@ServiceConnection`과 충돌을 피하려면 사용자 `JdbcConnectionDetails`에 별도 `@ConditionalOnProperty("bot.db.host")` 가드가 필요하다.

**결론 (방식 A)**: `ConnectionDetails`는 "이미 특정 커넥션 객체(예: Testcontainers, Vault)에서 URL/자격증명을 공급할 때" 쓰는 SPI이지, **`bot.*` 네임스페이스로 Spring Boot 전체 설정 트리를 재루팅하는 일반 해법이 아니다.** 프로퍼티 빈 재등록(`@Bean @Primary`)은 `@ConditionalOnProperty`와 `LoggingApplicationListener`를 우회해 조용한 기능 누락을 유발하므로 권장할 수 없다.

---

## 2. 방식 B: `EnvironmentPostProcessor` / 커스텀 `PropertySource` 매핑 (Prefix Aliasing)

### 2.1 Spring Boot `4.2.1` 등록 메커니즘과 패키지 변경 사항

Spring Boot `4.2.1` 소스(`spring-boot-4.2.1-sources.jar`)에서 확인한 `EnvironmentPostProcessor`의 정확한 계약은 다음과 같다.

- **패키지 이동 (Spring Boot 4.0 브레이킹 체인지)**:
  - Spring Boot 3.x: `org.springframework.boot.env.EnvironmentPostProcessor`
  - **Spring Boot 4.0+ (`4.2.1`)**: **`org.springframework.boot.EnvironmentPostProcessor`** (`@since 4.0.0`)
- **등록 방식**: `META-INF/spring.factories`가 **계속 공식 등록 경로**다.
  - `EnvironmentPostProcessorApplicationListener` → `SpringFactoriesEnvironmentPostProcessorsFactory`가 `SpringFactoriesLoader.load(EnvironmentPostProcessor.class, argumentResolver)`로 로드하며, `spring-boot-4.2.1.jar` 자체의 `META-INF/spring.factories`에도 `org.springframework.boot.EnvironmentPostProcessor=...` 키로 5개의 내장 구현체가 등록되어 있다.
  - (참고: `@AutoConfiguration`은 `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`로 분리되었지만, `EnvironmentPostProcessor`는 `ApplicationContext` 생성 이전에 실행되므로 `META-INF/spring.factories`를 유지한다.)

### 2.2 실행 시점 및 생명주기 우선순위

Spring Boot `4.2.1`에서 `ApplicationEnvironmentPreparedEvent`가 발행될 때 리스너 실행 순서:

1. `SpringBootContextLoader.PrepareEnvironmentListener` (`PriorityOrdered`, `Ordered.HIGHEST_PRECEDENCE`) — 테스트 시 `@SpringBootTest(properties = ...)` 및 `@TestPropertySource`를 `Environment`에 추가.
2. `EnvironmentPostProcessorApplicationListener` (`DEFAULT_ORDER = Ordered.HIGHEST_PRECEDENCE + 10`):
   - 내부 `EnvironmentPostProcessor` 목록을 `@Order`/`Ordered` 순으로 실행.
   - `ConfigDataEnvironmentPostProcessor.ORDER = Ordered.HIGHEST_PRECEDENCE + 10` — `application.yml`, `./config/application.yml`, `spring.config.import`(`.env`) 로딩 완료.
   - **커스텀 `BotEnvironmentPostProcessor`** (`getOrder() = ConfigDataEnvironmentPostProcessor.ORDER + 1` 또는 `Ordered.LOWEST_PRECEDENCE`) — 모든 설정 파일과 OS 환경변수가 적재된 직후 실행!
3. `LoggingApplicationListener` (`DEFAULT_ORDER = Ordered.HIGHEST_PRECEDENCE + 20`) — `logging.*` 바인딩 및 Logback 초기화.
4. `ApplicationContextInitializer` 실행 (`@DynamicPropertySource`가 `propertySources.addFirst("Dynamic Properties")` 수행).
5. `ApplicationContext.refresh()` — `@ConditionalOnProperty` 평가 → `@ConfigurationProperties` 바인딩.

즉, 커스텀 `EnvironmentPostProcessor`가 `ConfigDataEnvironmentPostProcessor` 이후에 실행되어 `bot.*` 키를 Spring 표준 키(`spring.datasource.*`, `management.opentelemetry.otlp.*`, `management.tracing.sampling.probability`, `logging.*`, `server.*`, `management.server.*` 등)로 투영하면 **`LoggingApplicationListener`, 모든 `@ConditionalOnProperty`/`OtlpEndpointCondition`, `@ConfigurationProperties`, `ConnectionDetails`가 100% 일관되게 동작한다.**

### 2.3 설계 시 반드시 지켜야 할 5가지 세부 계약

1. **반드시 `EnumerablePropertySource`(예: `MapPropertySource` 또는 `OriginTrackedMapPropertySource`)를 추가한다.**
   - `SpringConfigurationPropertySource`는 비열거형(`PropertySource`)일 경우 `SpringIterableConfigurationPropertySource`로 감싸지 못해 prefix 기반 바인딩(`Map`, `List`, relaxed binding의 `containsDescendantOf`)이 제한된다.
   - Actuator `/actuator/env`(`EnvironmentEndpoint.getEnvironmentDescriptor()`, `spring-boot-actuator:4.2.1`)도 `if (source instanceof EnumerablePropertySource)` 분기만 열거해 출력한다.
2. **`MutablePropertySources` 삽입 위치(우선순위) 설계**:
   - `addFirst(...)`로 맨 앞에 넣으면 사용자가 비상 탈출구로 `./config/application.yml`이나 `-Dspring.datasource.url=...`에 표준 Spring 키를 직접 지정해도 `bot.*` 투영에 덮여버린다.
   - 반대로 `addLast(...)`에 넣으면 `classpath:/application.yml`에 기본값이 있는 키(예: `logging.level.root: INFO`)를 `BOT_LOGGING_LEVEL_ROOT=DEBUG`가 덮지 못한다.
   - **권장 배치**: `classpath:/application.yml` 직전(또는 `classpath:/application.yml`에 충돌하는 기본값을 두지 않고 `addLast`/`addBefore(defaultProperties)` 배치)에 두고, **명시적 표준 Spring 키가 상위 소스(OS env, `./config/application.yml`, `@SpringBootTest(properties=...)`)에 이미 존재하면 투영을 생략하거나 낮은 우선순위에 둔다.**
   - `@DynamicPropertySource`는 이후 단계에서 `addFirst`되므로 `IgnoreUserE2ETest`의 `spring.datasource.*` 오버라이드는 어떤 위치에서도 자동으로 최우선 적용된다.
3. **`Binder` + `.env` 대문자 스네이크케이스(`BOT_*`) 보정**:
   - `Binder.get(environment)`로 `bot.*`를 읽으면 OS 환경변수(`BOT_DB_HOST`)와 YAML(`bot.db.host`)은 모두 relaxed binding으로 읽힌다.
   - 단, `.env` 파일(`OriginTrackedMapPropertySource`)에 `BOT_DB_HOST=...`가 적힌 경우 `DefaultPropertyMapper`는 이를 `bot.db.host`로 매핑하지 못한다(섹션 4.1 참조). `EnvironmentPostProcessor`가 `bot.db.host`와 `BOT_DB_HOST`를 함께 조회(또는 `.env` 전용 정규화)하면 **`.env`·OS env·YAML 3종 모두에서 `BOT_*` / `bot.*`가 동일하게 동작**한다.
4. **선택적 설정(특히 OTLP)의 안전한 생략**:
   - `bot.otlp.endpoint`가 미설정 또는 공백(`StringUtils.hasText(...) == false`)이면 `management.opentelemetry.otlp.endpoint` 키를 **투영 맵에 아예 넣지 않는다.**
   - 그러면 `OtlpEndpointCondition`이 깔끔하게 `noMatch`가 되어 트레이싱/로깅 Exporter가 비활성화되고, 필요하다면 `management.otlp.metrics.export.enabled=false`도 함께 투영해 로컬/미설정 환경에서 `localhost:4318` 연결 실패 로그까지 원천 차단할 수 있다.
5. **Actuator `/env` 마스킹(Sanitization) & AOT & 프로젝트 규약**:
   - Spring Boot 3+/4.x Actuator `/actuator/env`는 기본적으로 `management.endpoint.env.show-values=NEVER`이므로 모든 값이 `******`로 마스킹된다. 만약 `WHEN_AUTHORIZED`를 쓰더라도 `password`, `token`, `secret` 등 표준 키 패턴을 유지해야 `Sanitizer`가 안전하다(`bot.db.password` → `spring.datasource.password`, `bot.token`은 그대로).
   - **AOT 호환성**: `EnvironmentPostProcessorApplicationListener.onApplicationEnvironmentPreparedEvent()`는 AOT 런타임에서도 `META-INF/spring.factories`에 등록된 `EnvironmentPostProcessor`를 그대로 로드해 실행한다(`addAotGeneratedEnvironmentPostProcessorIfNecessary()`는 AOT 생성 프로세서를 *추가*할 뿐 기존 프로세서를 대체하지 않음). 단, GraalVM native image까지 고려한다면 리플렉션 없이 정적 매핑 테이블을 사용하는 것이 안전하다.
   - **레포 규약 적합성**: `:configuration` 모듈(이미 `@NullMarked` 및 `coverage-conventions` 적용)에 배치하고 `korConverter/configuration/src/main/resources/META-INF/spring.factories`에 등록하면, `ArchitectureTest`(도메인·애플리케이션 순수성 및 전 패키지 `@NullMarked` 강제)와 NullAway `ERROR` 게이트를 완벽히 준수하며 단위 테스트(`MockEnvironment` / `ApplicationContextRunner`)로 100% 검증할 수 있다.

---

## 3. 방식 C: 내장 `classpath:/application.yml` 플레이스홀더 포워딩

내장 `korConverter/boot/src/main/resources/application.yml`에서 표준 Spring 키에 `${...}` 플레이스홀더를 걸어 `bot.*` 값을 전달하는 방식이다.

```yaml
spring:
  datasource:
    url: jdbc:postgresql://${bot.db.host:localhost}:${bot.db.port:5432}/${bot.db.name:kor}
    username: ${bot.db.username:postgres}
    password: ${bot.db.password:}
```

### 3.1 Spring Relaxed Binding과의 실제 상호작용 (`PropertySourcesPlaceholdersResolver` 소스 검증)

`spring-boot:4.2.1`의 `PropertySourcesPlaceholdersResolver.resolvePlaceholder(String)`과 `spring-core:7.1.1`의 `SystemEnvironmentPropertySource.resolvePropertyName(String)`을 확인한 결과, **소스에 따라 동작이 갈린다.**

1. **OS 환경변수 (`systemEnvironment`, `SystemEnvironmentPropertySource`)**:
   - `SystemEnvironmentPropertySource.getProperty("bot.db.host")`는 내부적으로 `resolvePropertyName("bot.db.host")`를 호출해 `.`과 `-`를 `_`로 치환하고 대문자로 변환한 `BOT_DB_HOST`를 찾는다.
   - 따라서 OS 환경변수 `BOT_DB_HOST=db.internal`은 `${bot.db.host}` 플레이스홀더로 **정상 해석된다.**
2. **`./config/application.yml` (`OriginTrackedMapPropertySource`)**:
   - YAML에 `bot.db.host: db.internal`로 선언하면 키가 정확히 `"bot.db.host"`이므로 `${bot.db.host}`로 **정상 해석된다.**
3. **`.env` 파일 (`spring.config.import: optional:file:.env[.properties]`) — 치명적 비호환 지점**:
   - `PropertiesPropertySourceLoader`가 생성하는 `OriginTrackedMapPropertySource`는 `MapPropertySource` 기반으로 **`getProperty(String)`에서 relaxed 변환을 수행하지 않는다(정확한 키 일치만 조회).**
   - 또한 `Binder`가 사용하는 `DefaultPropertyMapper`(`spring-boot:4.2.1`)는 `ConfigurationPropertyName.adapt(name, '.')`을 호출하며 `_`를 유효하지 않은 문자로 제거한다(`BOT_DB_HOST` → `botdbhost`).
   - 결과적으로 `.env`에 통상적인 셸/Docker Compose 형식인 `BOT_DB_HOST=localhost`를 적으면:
     - `${bot.db.host}` → **매칭 실패 (기본값으로 폴백 또는 기동 실패)**
     - `@ConfigurationProperties("bot.db")` → **바인딩 실패**
     - `${BOT_DB_HOST}` → 매칭 성공 (단, 이 경우 반대로 `./config/application.yml`에 `bot.db.host: localhost`를 써도 `${BOT_DB_HOST}`가 이를 읽지 못한다!)

| 설정 입력 방식 | `${bot.db.host}` 해석 | `${BOT_DB_HOST}` 해석 | `@ConfigurationProperties("bot.db")` 바인딩 |
|---|---|---|---|
| OS 환경변수 `BOT_DB_HOST=x` | **성공** (`SystemEnvironmentPropertySource`) | **성공** | **성공** (`SystemEnvironmentPropertyMapper`) |
| `./config/application.yml`의 `bot.db.host: x` | **성공** | **실패** | **성공** (`DefaultPropertyMapper`) |
| `.env`의 `BOT_DB_HOST=x` (`[.properties]`) | **실패** | **성공** | **실패** (`botdbhost`로 변환됨) |
| `.env`의 `bot.db.host=x` (`[.properties]`) | **성공** | **실패** | **성공** (단, `source .env` / Docker Compose와 비호환) |

> **이 표가 보여주는 결정적 사실**: 내장 `application.yml` 플레이스홀더만으로는 **"`.env`에 `BOT_DB_HOST=...`를 쓰고, `./config/application.yml`에는 `bot.db.host: ...`를 쓰며, OS 환경변수에도 `BOT_DB_HOST=...`를 쓰는"** 3종 입력을 동시에 만족시킬 수 없다.

### 3.2 빈 값 / 기본값 처리와 `@ConditionalOnProperty` 충돌 (OTLP 크래시 케이스)

Spring Boot `4.2.1`에서 `OtlpProperties`(`@ConfigurationProperties("management.opentelemetry.otlp")`, `@since 4.2.0`)가 도입되어 아래처럼 단일 엔드포인트 설정이 가능해졌다.

```yaml
management:
  opentelemetry:
    otlp:
      endpoint: ${bot.otlp.endpoint:}
```

그러나 **플레이스홀더에 빈 기본값(`${...:}`)을 넣으면 `bot.otlp.endpoint` 미설정 시 기동이 크래시한다.** 실제 실행 경로(`spring-boot-autoconfigure:4.2.1`, `spring-boot-opentelemetry:4.2.1`, `spring-boot-micrometer-tracing-opentelemetry:4.2.1`):

1. `bot.otlp.endpoint` 미설정 → `management.opentelemetry.otlp.endpoint` 값이 빈 문자열 `""`로 해석됨.
2. `OtlpTracingConfigurations.ConnectionDetails.OtlpEndpointCondition`이 `@ConditionalOnProperty("management.opentelemetry.otlp.endpoint")` 평가.
3. `OnPropertyCondition.Spec.collectProperties()`가 `resolver.containsProperty(...) == true`, `isMatch("", "")` → `!"false".equalsIgnoreCase("")` → **`true`(매치!)** 반환.
4. `PropertiesOtlpTracingConnectionDetails.getUrl(Transport.HTTP)`가 `OtlpProperties.resolveEndpoint(null, "v1/traces")` 호출.
5. `OtlpProperties.resolveEndpoint()`는 `this.endpoint == null`만 검사하므로 `this.endpoint = ""`일 때 `"" + "/" + "v1/traces"` = **`"/v1/traces"`** 반환.
6. `OtlpHttpSpanExporter.builder().setEndpoint("/v1/traces")`가 스킴/호스트 없는 잘못된 URI로 `IllegalArgumentException`을 던져 컨텍스트 기동 실패. (로깅 Exporter도 `"/v1/logs"`로 동일 실패, 메트릭 Exporter는 `"/v1/metrics"`로 폴백 우회.)

플레이스홀더에 기본값을 빼면(`endpoint: ${bot.otlp.endpoint}`) `PlaceholderResolutionException`으로 기동이 실패하므로, 내장 `application.yml` 플레이스홀더 방식에서는 **"OTLP 엔드포인트가 있을 때만 켜고, 없으면 깔끔히 끄는" 선택적 구성을 표현하기 매우 까다롭다** (프로파일 분리 또는 기본 URL `http://localhost:4318` 강제 + 실패 로그 감수 필요).

### 3.3 `./config/application.yml` 오버라이드 동작

내장 `classpath:/application.yml`에 플레이스홀더가 있을 때 외부 `./config/application.yml`에서 값을 덮는 동작은 두 경로 모두 가능하다.
- `bot.db.host: custom-host`만 덮으면 내장 `application.yml`의 `spring.datasource.url: jdbc:postgresql://${bot.db.host}:...`가 상위 `PropertySource`의 `bot.db.host`를 참조해 반영된다.
- `spring.datasource.url: jdbc:postgresql://...`를 직접 덮으면 `./config/application.yml`이 `classpath:/application.yml`보다 우선순위가 높으므로 내장 플레이스홀더 전체가 대체된다.
- 단, `spring.datasource.url`처럼 조합형 URL은 테스트(`@SpringBootTest`에서 `spring.datasource.url`만 주입) 시 `classpath:/application.yml`이 로드되면 미해석 `${bot.db.host}`가 다른 키(예: `bot.token`)에 남아있을 경우 기동 시점에 바인딩 오류를 일으킬 수 있다.

---

## 4. `.env` 및 `./config/application.yml` 로딩·우선순위·경로 정합성

### 4.1 Spring Boot `4.2.1`의 `spring.config.import: optional:file:.env[.properties]` 공식 동작과 파서 제약

Spring Boot `4.2.1`의 `StandardConfigDataLocationResolver` + `FileHint` + `PropertiesPropertySourceLoader` + `OriginTrackedPropertiesLoader` 소스 기준:

- **확장자 및 인코딩 힌트 문법 (`FileHint.java`)**:
  - 확장자가 없는 `.env` 파일은 `[.properties]` 힌트로 `PropertiesPropertySourceLoader`에 연결된다.
  - **`OriginTrackedPropertiesLoader.load(null)`은 기본 문자셋이 `ISO-8859-1`**이므로, UTF-8 값(한글 등)이 포함될 수 있다면 Spring Boot 공식 인코딩 힌트를 함께 지정해야 한다:
    ```yaml
    spring:
      config:
        import: "optional:file:.env[.properties][encoding=UTF-8]"
    ```
    (`FileHint.from()`은 후미의 연속된 `[...]` 그룹을 모두 파싱해 확장자(`.properties`)와 `encoding=UTF-8`을 동시에 추출한다.)
- **파싱 제약 (`OriginTrackedPropertiesLoader.java` 기준 — 표준 dotenv와 다름!)**:
  1. **따옴표 미제거**: `BOT_TOKEN="my-token"`을 적으면 값에 양쪽 큰따옴표가 그대로 포함되어 `"\"my-token\""`이 된다.
  2. **`export` 키워드 미지원**: `export BOT_DB_HOST=localhost`는 키가 `export`, 값이 `BOT_DB_HOST=localhost`로 파싱된다.
  3. **인라인 `#` 주석 미지원**: `BOT_DB_PORT=5432 # postgres`는 값이 `"5432 # postgres"`가 된다(`#`와 `!`는 줄 시작에서만 주석).
  4. **구분자 및 이스케이프**: `=`뿐 아니라 `:`도 키-값 구분자로 인식하며, `\`는 Java `.properties` 이스케이프(`\n`, `\t`, `\uxxxx`, 줄 연결 `\<LF>`)로 처리된다. 따라서 값에 `\`가 들어가면 이스케이프가 필요하다.
  5. **키 매핑 비대칭 (섹션 3.1 참조)**: `OriginTrackedMapPropertySource`는 `DefaultPropertyMapper`를 쓰므로 `.env`에 `BOT_DB_HOST=localhost`를 써도 `bot.db.host`로 자동 relaxed binding 되지 않는다.

### 4.2 정확한 우선순위 체계 (`ConfigDataEnvironment` + `ContributorIterator` 소스 기준)

`ConfigDataEnvironment.DEFAULT_SEARCH_LOCATIONS`:
1. `optional:classpath:/;optional:classpath:/config/`
2. `optional:file:./;optional:file:./config/;optional:file:./config/*/`

`ConfigDataEnvironment.getInitialImportContributors()`는 `DEFAULT_SEARCH_LOCATIONS`를 역순 등록하고, `ContributorIterator`는 각 contributor의 자식(`spring.config.import`)을 부모보다 먼저(높은 우선순위로) 적용한다.

따라서 `spring.config.import: optional:file:.env[.properties][encoding=UTF-8]`을 **어디에 선언하느냐**에 따라 `.env`의 우선순위가 달라진다.

#### 케이스 1: 내장 `classpath:/application.yml` 내부에 `spring.config.import` 선언 시 (일반적인 구성)
(높은 우선순위 → 낮은 우선순위)
1. 테스트 `@DynamicPropertySource` / 커맨드라인 인자(`--key=val`) / `@SpringBootTest(properties=...)`
2. `SPRING_APPLICATION_JSON`
3. JVM 시스템 프로퍼티 (`-D...`)
4. **OS 환경변수 (`systemEnvironment`)**
5. `file:./config/*/` (예: Kubernetes ConfigMap 볼륨 마운트)
6. **`file:./config/application.yml`**
7. `file:./application.yml`
8. **`.env`** (`classpath:/application.yml`의 자식 import이므로 `classpath:/application.yml`보다는 높고, `./config/application.yml`보다는 낮음)
9. **`classpath:/application.yml`**

> **실무 해석**: 케이스 1에서는 로컬 개발 시 `.env`로 간편하게 값을 채우고, 필요 시 `./config/application.yml`이나 OS 환경변수로 `.env`를 덮어쓸 수 있어 자연스럽다. (단, `.env`가 `./config/application.yml`을 덮게 하고 싶다면 `./config/application.yml` 내부에서 import하거나 `SPRING_CONFIG_IMPORT` 환경변수/CLI 인자로 전달해야 하며, 이 경우 `.env`가 `INITIAL_IMPORT`로 올라가 **OS 환경변수 > `.env` > `./config/application.yml` > `classpath:/application.yml`** 순이 된다.)

### 4.3 이 레포의 3가지 실행 경로와 `./config/` 충돌 분석

| 실행 경로 | 기본 `workingDir` | `file:./config/application.yml` / `file:.env` 해석 위치 | 현재 레포의 주의·충돌 사항 |
|---|---|---|---|
| `./gradlew :boot:bootRun` | **`<repo>/korConverter/boot`** (`settings.gradle.kts`의 `project(":boot").projectDir` + `BootRun extends JavaExec` 기본값) | `<repo>/korConverter/boot/config/application.yml`, `<repo>/korConverter/boot/.env` | **레포 루트가 아님!** `boot-conventions.gradle.kts`(또는 `korConverter/boot/build.gradle.kts`)에 `tasks.named<BootRun>("bootRun") { workingDir = rootProject.projectDir }` 설정이 없으면 레포 루트의 `.env`와 `./config/application.yml`을 찾지 못한다. |
| `java -jar korConverter/boot/build/libs/*.jar` (레포 루트 실행) | **`<repo>`** | `<repo>/config/application.yml`, `<repo>/.env` | 현재 `<repo>/config/`는 이미 Checkstyle 설정 디렉터리(`config/checkstyle/checkstyle.xml`)가 점유 중이다. |
| Jib 컨테이너 (`boot-conventions.gradle.kts` + `deploy/docker-compose.yml`) | **`/app`** | 현재 `jvmFlags`에 `-Dspring.config.location=file:./cfg/application.yml` 고정 | **`spring.config.location`은 `DEFAULT_SEARCH_LOCATIONS` 전체를 대체한다!** 이 플래그가 남아있으면 내장 `classpath:/application.yml`과 `./config/application.yml`이 **전혀 로드되지 않는다.** 내장 `application.yml` + 외부 오버라이드 모델로 전환하려면 `jvmFlags`에서 `-Dspring.config.location`을 제거(Spring Boot 기본 검색 경로 `/app/config/application.yml` 활용)하거나 `spring.config.additional-location`으로 변경해야 한다. |

#### 레포 루트 `./config/checkstyle/` 점유 영향
- Spring Boot의 `DEFAULT_SEARCH_LOCATIONS` 중 `optional:file:./config/*/`는 `./config/`의 직계 하위 디렉터리(즉 `./config/checkstyle/`) 안에서 `application.{properties,xml,yml,yaml}`을 찾는다. `checkstyle.xml`은 파일명이 일치하지 않으므로 **런타임 에러나 오동작은 발생하지 않는다.**
- 다만 `./config/`는 Git으로 추적되는 빌드 도구 설정 디렉터리이므로, 여기에 로컬/운영 비밀값이 들어갈 수 있는 `config/application.yml`을 함께 둘 경우:
  - `.gitignore`에 `config/application*.yml` / `config/application*.yaml` / `config/application*.properties` 및 `.env`를 명시적으로 추가해 커밋 유출을 방지해야 한다.
  - 또한 `AGENTS.md`·`README.md`·`deploy/docker-compose.yml`(현재 `./cfg:/app/cfg` 볼륨 마운트)의 경로 규약과 일관되게 `./config/`로 통일할지, 아니면 Jib/운영 경로를 `optional:file:./config/`로 맞출지 설계 결정(Ticket-3 / ADR)에서 확정해야 한다.

---

## 5. 종합 비교 및 권고안

| 평가 기준 | 방식 A: 프로퍼티 빈 재루팅 (`@Primary` / `ConnectionDetails`) | 방식 B: `EnvironmentPostProcessor` (Prefix Aliasing) | 방식 C: 내장 `application.yml` 플레이스홀더 |
|---|---|---|---|
| DB(`spring.datasource.*`, `hikari.*`, `flyway.*`) | 부분 가능 (`hikari.*`, `flyway.enabled` 등 누락) | **완전 지원** | 가능 (단, `.env` 키 불일치 주의) |
| OTLP 3종 시그널 & 조건부 on/off | **불가/누락** (`OtlpEndpointCondition`, `OnEnabled*ExportCondition` 우회) | **완전 지원** (미설정 시 키 생략으로 크래시 없음) | **취약** (`${...:}` 빈 문자열 시 기동 크래시) |
| `logging.*` (`LoggingApplicationListener`) | **원천 불가** (빈 생성 전 실행) | **완전 지원** (`HIGHEST_PRECEDENCE + 10 < + 20`) | 가능 |
| `.env`(`BOT_*`) + YAML(`bot.*`) + OS env(`BOT_*`) 3종 동시 호환 | `.env` `BOT_*` 바인딩 불가 | **완전 지원** (단일 정규화 로직으로 3종 통합) | **불가** (`${bot.*}`는 `.env`의 `BOT_*` 미인식, `${BOT_*}`는 YAML의 `bot.*` 미인식) |
| 표준 Spring 키 비상 오버라이드 (`./config/application.yml`, `@DynamicPropertySource`) | `@Primary` 시 테스트 `@DynamicPropertySource` 충돌 | **완전 지원** (배치 순서 + `@DynamicPropertySource` `addFirst`) | **완전 지원** |
| 구현·유지보수 복잡도 | 높음 (자동설정 내부 구현에 강한 결합, 업그레이드 취약) | 중간 (`:configuration` 모듈 내 단일 클래스 + `spring.factories` + 단위 테스트) | 낮음 (YAML 파일 1개) |
| 레포 아키텍처·빌드 게이트(`@NullMarked`, ArchUnit, 커버리지) | 모듈 결합 증가 | **높은 적합성** (`:configuration` 격리, 100% 테스트 가능) | 적합 |

### 권고 방향 (Map #119 후속 설계 입력)

1. **프로퍼티 빈 등록 위치 재루팅(방식 A)은 채택하지 않는다.** Spring Boot `4.2.1`의 `@ConditionalOnProperty`·`OtlpEndpointCondition`·`LoggingApplicationListener`가 모두 빈 바인딩 이전의 원시 `Environment`를 조회하므로, `bot.*` 통합 목표를 달성할 수 없고 업그레이드 내성도 떨어진다.
2. **권장 조합 — 방식 B(`EnvironmentPostProcessor`) + 최소 내장 `classpath:/application.yml`**:
   - **내장 `classpath:/application.yml`**에는 환경과 무관한 불변 기본값(`spring.application.name`, `spring.datasource.driver-class-name`, `spring.flyway.*`, `management.endpoints.web.exposure.include`, `spring.config.import: optional:file:.env[.properties][encoding=UTF-8]`)만 둔다.
   - **`:configuration` 모듈의 `org.springframework.boot.EnvironmentPostProcessor`**(`META-INF/spring.factories`, `ConfigDataEnvironmentPostProcessor.ORDER + 1`)가 `bot.*` / `BOT_*`(OS env, `./config/application.yml`, `.env` 모두 포함)를 읽어 Spring 표준 키(`spring.datasource.*`, Spring Boot `4.2.0+` 공통 `management.opentelemetry.otlp.*`, `management.tracing.sampling.probability`, `logging.*`, `server.*`, `management.server.*`)로 투영한다.
   - `bot.otlp.endpoint`가 비어 있으면 `management.opentelemetry.otlp.endpoint`를 투영하지 않고 `management.otlp.metrics.export.enabled=false`를 투영해 OTLP 미설정 시 크래시와 불필요한 재시도 로그를 모두 방지한다.
   - `:boot:bootRun`의 `workingDir = rootProject.projectDir` 설정, Jib의 `-Dspring.config.location` 제거(또는 `additional-location` 전환), `.gitignore`의 `.env` 및 `config/application*.yml` 차단을 함께 묶어 실행 경로 3종을 일원화한다.

---

## 참고 출처 (Primary Sources)

### Spring Boot `4.2.1` & Spring Framework `7.1.1` 공식 소스 코드
- `spring-boot-4.2.1-sources.jar` / `spring-boot-4.2.1.jar`:
  - `org.springframework.boot.EnvironmentPostProcessor` (`@since 4.0.0`, 패키지 이동 및 `META-INF/spring.factories` 계약)
  - `org.springframework.boot.support.EnvironmentPostProcessorApplicationListener` (`DEFAULT_ORDER = Ordered.HIGHEST_PRECEDENCE + 10`, AOT 처리)
  - `org.springframework.boot.support.SpringFactoriesEnvironmentPostProcessorsFactory`
  - `org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor` (`ORDER = Ordered.HIGHEST_PRECEDENCE + 10`)
  - `org.springframework.boot.context.config.ConfigDataEnvironment` (`DEFAULT_SEARCH_LOCATIONS`, `getInitialImportContributors`, `applyToEnvironment`)
  - `org.springframework.boot.context.config.ConfigDataEnvironmentContributor` (`ContributorIterator` 순회 순서)
  - `org.springframework.boot.context.config.StandardConfigDataLocationResolver` & `FileHint` (`[.properties][encoding=UTF-8]` 힌트 파싱)
  - `org.springframework.boot.env.PropertiesPropertySourceLoader` & `OriginTrackedPropertiesLoader` (ISO-8859-1 기본 인코딩, 따옴표·주석·이스케이프 파싱)
  - `org.springframework.boot.context.logging.LoggingApplicationListener` (`DEFAULT_ORDER = Ordered.HIGHEST_PRECEDENCE + 20`)
  - `org.springframework.boot.context.properties.ConfigurationPropertiesBeanRegistrar` & `ConfigurationPropertiesBean` (`findAnnotation` 우선순위)
  - `org.springframework.boot.context.properties.bind.PropertySourcesPlaceholdersResolver`
  - `org.springframework.boot.context.properties.source.DefaultPropertyMapper` & `SystemEnvironmentPropertyMapper` & `SpringConfigurationPropertySource`
  - `META-INF/spring.factories`
- `spring-boot-autoconfigure-4.2.1-sources.jar`:
  - `org.springframework.boot.autoconfigure.condition.OnPropertyCondition` (`isMatch` 빈 문자열 평가 로직)
- `spring-boot-jdbc-4.2.1-sources.jar`:
  - `org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration` (`EmbeddedDatabaseCondition`, `PooledDataSourceCondition`)
  - `org.springframework.boot.jdbc.autoconfigure.DataSourceConfiguration` (`Hikari` `@ConfigurationProperties("spring.datasource.hikari")`)
  - `org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails`
- `spring-boot-flyway-4.2.1-sources.jar`:
  - `org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration` (`@ConditionalOnBooleanProperty("spring.flyway.enabled")`, `FlywayDataSourceCondition`)
  - `org.springframework.boot.flyway.autoconfigure.FlywayConnectionDetails`
- `spring-boot-opentelemetry-4.2.1-sources.jar`:
  - `org.springframework.boot.opentelemetry.autoconfigure.OtlpProperties` (`@since 4.2.0`, `@ConfigurationProperties("management.opentelemetry.otlp")`, `resolveEndpoint`)
  - `org.springframework.boot.opentelemetry.autoconfigure.OpenTelemetryResourceAttributes`
  - `org.springframework.boot.opentelemetry.autoconfigure.logging.OnEnabledLoggingExportCondition`
  - `org.springframework.boot.opentelemetry.autoconfigure.logging.otlp.OtlpLoggingAutoConfiguration`, `OtlpLoggingConfigurations`, `OtlpLoggingConnectionDetails`
- `spring-boot-micrometer-tracing-opentelemetry-4.2.1-sources.jar` & `spring-boot-micrometer-tracing-4.2.1-sources.jar`:
  - `org.springframework.boot.micrometer.tracing.autoconfigure.OnEnabledTracingExportCondition` & `TracingProperties`
  - `org.springframework.boot.micrometer.tracing.opentelemetry.autoconfigure.otlp.OtlpTracingAutoConfiguration`, `OtlpTracingConfigurations`, `OtlpTracingConnectionDetails`
- `spring-boot-micrometer-metrics-4.2.1-sources.jar`:
  - `org.springframework.boot.micrometer.metrics.autoconfigure.export.OnMetricsExportEnabledCondition`
  - `org.springframework.boot.micrometer.metrics.autoconfigure.export.otlp.OtlpMetricsExportAutoConfiguration`, `OtlpMetricsPropertiesConfigAdapter`, `OtlpMetricsConnectionDetails`
- `spring-boot-actuator-4.2.1-sources.jar`:
  - `org.springframework.boot.actuate.env.EnvironmentEndpoint` (`EnumerablePropertySource` 열거)
- `spring-boot-test-4.2.1-sources.jar`:
  - `org.springframework.boot.test.context.SpringBootContextLoader` (`PrepareEnvironmentListener`, `ContextCustomizerAdapter`)
- `spring-boot-gradle-plugin-4.2.1-sources.jar`:
  - `org.springframework.boot.gradle.tasks.run.BootRun` & `org.springframework.boot.gradle.plugin.JavaPluginAction`
- `spring-core-7.1.1-sources.jar`:
  - `org.springframework.core.env.SystemEnvironmentPropertySource` (`resolvePropertyName`)

### Spring Boot 공식 레퍼런스 문서
- Externalized Configuration (`spring.config.import`, extensionless files, encoding, precedence): https://docs.spring.io/spring-boot/reference/features/externalized-config.html
- Common OTLP Configuration (`management.opentelemetry.otlp.*`): https://docs.spring.io/spring-boot/reference/actuator/observability.html
- Spring Boot 4 API (`org.springframework.boot.EnvironmentPostProcessor`, `ConnectionDetails`): https://docs.spring.io/spring-boot/api/java/org/springframework/boot/EnvironmentPostProcessor.html
