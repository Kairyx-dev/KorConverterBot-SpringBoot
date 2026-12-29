# Logback 1.6.10 + Spring Boot 4.2.1 내장 `logback-spring.xml` 조건부 Appender 제어 조사

- **이슈**: [#122](https://github.com/Kairyx-dev/KorConverterBot-SpringBoot/issues/122) (`[Map #119 / Ticket-3]`)
- **조사 기준일**: 2026-12-29
- **검증 대상 런타임**: Spring Boot `4.2.1`, Logback `1.6.8` / `1.6.10`, OpenTelemetry Logback Appender `2.34.0-alpha`

---

## 핵심 결론 (TL;DR)

1. **추가 외부 의존성(Janino 등) 없이 네이티브 조건 분기가 가능하다.** Logback `1.5.37+` / `1.6.x`에서 Janino 기반 `<if condition="...">` 속성은 보안상 완전 제거되어 동작하지 않지만, `logback-core`에 내장된 **`<condition class="ch.qos.logback.core.boolex.PropertyEqualityCondition|ExpressionPropertyCondition">` 선행 형제 요소 + `<if><then>...</then><else>...</else></if>`**(`1.5.20` / `1.5.24` 도입)를 사용하면 추가 라이브러리 없이 Spring 프로퍼티 기반 조건 분기가 가능하다.
2. **파일 로그 `off` 시 빈 파일·디렉터리 미생성의 유일한 XML 보장 조건**: `<condition>` + `<if>`를 반드시 **`<configuration>` 최상위(Phase 1)** 에 배치하고, **`<appender name="file">` 선언과 `<root><appender-ref ref="file"/></root>` 참조를 모두 `<then>` 블록 안에 함께 감싸야** 한다. 필터(`ThresholdFilter=OFF` 등)나 `<root>` 내부 중첩 `<if>`는 `RollingFileAppender.start()` → `FileAppender.openFile()`을 막지 못해 디스크에 `log/` 디렉터리와 빈 `kor-bot.log`가 생성된다.
3. **기존 구성 요소 호환성 핵심 주의점 3가지**:
   - **`scan="true"` 제거 필수**: 현재 `runtime/cfg/logback-spring.xml`의 `scan="true"`는 `<springProperty>`와 비호환이며(재로딩 시 `ReconfigureOnChangeTask`가 `SpringBootJoranConfigurator` 대신 일반 `JoranConfigurator`를 생성), 클래스패스 JAR 내장 리소스는 파일 감시 대상도 아니다.
   - **`logging.structured.format.console: ecs` 충돌/무시**: 커스텀 `logback-spring.xml`이 존재하면 `DefaultLogbackConfiguration`이 실행되지 않으므로, 현재 `runtime/cfg/application.yml`의 `logging.structured.format.console: ecs`는 `<Pattern>` 인코더에 의해 **완전히 무시**되고 있다. 커스텀 XML에서 ECS를 유지하려면 `org.springframework.boot.logging.logback.StructuredLogEncoder`를 명시적으로 분기해야 한다.
   - **`OpenTelemetryAppenderInstaller` & `TimeZoneDefiner` 안전**: `otel` Appender가 조건부로 비활성화되어도 `OpenTelemetryAppender.install(...)`은 등록된 Appender만 순회하므로 안전한 no-op이며, `TimeZoneDefiner`는 Spring Boot의 2단계 초기화 중 `ApplicationEnvironmentPreparedEvent` 시점에 1회 실행되어 정상 동작한다. (부수 발견: `OpenTelemetryAppender` `2.34.0-alpha`에서 `<captureMdcAttributes>`는 `@Deprecated` 경고를 출력하므로 `<mdcAttributesIncluded>`로 교체를 권장한다.)
4. **버전 불일치 발견**: `gradle/libs.versions.toml`에는 `ch-qos-logback = "1.6.10"`이 선언되어 있으나 어느 모듈도 `libs.ch.qos.logback.*`를 참조하지 않아 실제 런타임 클래스패스에는 Spring Boot `4.2.1` BOM이 관리하는 **`1.6.8`** 이 해석된다. 단, 공식 릴리스 노트에 따르면 `1.6.9`–`1.6.10` 변경은 `KryoEncoder`/`KryoDecoder` 및 `TylerConfiguratorBase`에 한정되므로 본 문서의 모든 Joran·조건 분기·롤링 동작은 `1.6.8`과 `1.6.10`에서 동일하다.

---

## 0. 저장소 실제 해석 버전 검증

`gradle/libs.versions.toml`과 실제 Gradle 의존성 해석 결과(`:boot:dependencyInsight --dependency logback-core --configuration runtimeClasspath`)를 대조한 결과는 다음과 같다.

| 항목 | 선언/해석 값 | 근거 |
|---|---|---|
| `gradle/libs.versions.toml` 선언 | `ch-qos-logback = "1.6.10"` | `gradle/libs.versions.toml` (`ch-qos-logback-classic`, `ch-qos-logback-core` 정의) |
| 실제 `:boot` 런타임 해석 | `ch.qos.logback:logback-core:1.6.8`, `logback-classic:1.6.8` | `spring-boot-starter-logging:4.2.1` 전이 의존성; `korConverter/` 내 어느 `build.gradle.kts`도 `libs.ch.qos.logback.*`를 참조하지 않음 |
| `1.6.8` → `1.6.9` → `1.6.10` 차이 | `KryoEncoder`/`KryoDecoder` 스트림 v6 보안 강화 및 `TylerConfiguratorBase.isInternalDebugEnabled` 추가만 포함 | Logback 공식 릴리스 노트([logback.qos.ch/news.html](https://logback.qos.ch/news.html)), GitHub 태그 [`v_1.6.9`](https://github.com/qos-ch/logback/releases/tag/v_1.6.9), [`v_1.6.10`](https://github.com/qos-ch/logback/releases/tag/v_1.6.10) (2026-12-17) |

---

## 1. Logback 1.6.x의 `<if condition="...">` 지원 현황

### 1.1 Janino 기반 `<if condition="...">` 완전 제거

- **공식 변경 이력**: Logback `1.5.37`부터 임의 Java 표현식 평가로 인한 보안 취약점(RCE 위험)을 차단하기 위해 Janino 기반 `<if condition="...">` 평가 기능이 **완전 제거**되었으며, `1.6.x` 안정 계열(`1.6.8`–`1.6.10`) 전반에 유지된다([logback.qos.ch/news.html](https://logback.qos.ch/news.html)).
- **1차 소스 검증 (`logback-core-1.6.8.jar`)**:
  - `ch.qos.logback.core.model.processor.conditional.IfModelHandler#handle`:
    ```java
    String conditionStr = ifModel.getCondition();
    emitDeprecationWarningIfNecessary(conditionStr);

    if (micTopObject instanceof BranchState) {
        BranchState branchState = (BranchState) micTopObject;
        ifModel.setBranchState(branchState);
        mic.popObject();
    }
    ```
  - `condition="..."` 속성이 지정되어도 **표현식을 전혀 평가하지 않고** 경고 2줄(`The 'condition' attribute in <if> element is deprecated and slated for removal. Use <condition> element instead.` / `https://logback.qos.ch/codes.html#conditionAttributeDeprecation`)만 기록한다.
  - `IfModel.branchState`가 `null`로 남으므로 `ThenModelHandler`와 `ElseModelHandler`가 **양쪽 분기를 모두 `deepMarkAsSkipped()`로 건너뛴다**(Janino JAR를 수동 추가해도 복구되지 않음).

### 1.2 Janino 없는 네이티브 대안: `<condition>` + `PropertyCondition` (추가 의존성 0개)

Logback `1.5.20`에서 `PropertyCondition` 인터페이스와 `<condition>` 요소가 도입되었고 `1.5.24`에서 불리언 표현식 평가기 `ExpressionPropertyCondition`이 추가되어, **`logback-core` 자체만으로 조건 분기가 완결**된다([logback.qos.ch/manual/configuration.html#conditional](https://logback.qos.ch/manual/configuration.html#conditional)).

`logback-core-1.6.8.jar` 내 `ch.qos.logback.core.boolex` 패키지에 내장된 `PropertyCondition` 구현체 4종:

| 클래스 | 도입 버전 | XML 파라미터 | 동작 및 참고 |
|---|---|---|---|
| `PropertyEqualityCondition` | `1.5.20` | `<key>`, `<value>` | `p(key).equals(value)` (대소문자 구분, `null`이면 `false`). 단순 boolean 토글(`"true"`)에 가장 간결함 |
| `IsPropertyDefinedCondition` | `1.5.20` | `<key>` | `OptionHelper.propertyLookup(...) != null` |
| `IsPropertyNullCondition` | `1.5.20` | `<key>` | `OptionHelper.propertyLookup(...) == null` |
| `ExpressionPropertyCondition` | `1.5.24` | `<expression>` | 자체 Shunting-Yard RPN 파서 내장. 연산자 `!`, `&&`, `||`, `()`, 리터럴 `true`/`false`, 함수 `isNull("k")`, `isDefined("k")`, `propertyEquals("k", "v")`, `propertyContains("k", "v")` 지원. XML 본문에서는 `&&`를 `&amp;&amp;`로 이스케이프해야 하며 숫자 비교(`1 != 2`)는 미지원 |

### 1.3 `<condition>` + `<if>` 사용 시 반드시 지켜야 할 2가지 구조 규칙

1. **`<condition>`은 `<if>`의 직전 형제 요소(preceding sibling)여야 한다** (`ByPropertiesConditionModelHandler` ↔ `IfModelHandler`):
   - `ByPropertiesConditionModelHandler#postHandle`은 `propertyEvaluator.evaluate()` 결과(`IF_BRANCH` 또는 `ELSE_BRANCH`)를 `ModelInterpretationContext` 객체 스택 최상단에 `mic.pushObject(branchState)`로 적재한다.
   - 직후 실행되는 `IfModelHandler#handle`이 `mic.peekObject()`로 `BranchState`를 꺼내(`mic.popObject()`) `IfModel`에 설정한다.
   - `<condition>`을 `<if>`의 **자식**으로 잘못 배치하면 `IfModelHandler` 실행 시점에 스택에 `BranchState`가 없어 양쪽 분기가 모두 조용히 스킵된다.
2. **`<condition>` + `<if>`는 `<appender>`, `<logger>`, `<root>` 내부에 중첩할 수 없다** (`DefaultProcessor` + `IfNestedWithinSecondPhaseElementSC`):
   - `ByPropertiesConditionModel`, `IfModel`, `ThenModel`, `ElseModel`에는 `@PhaseIndicator`가 없어 **`ProcessingPhase.FIRST`**(1단계)로 분류된다(`DefaultProcessor#determineProcessingPhase`).
   - 반면 `AppenderModel`, `LoggerModel`, `RootLoggerModel`은 모두 `@PhaseIndicator(phase = ProcessingPhase.SECOND)`(2단계)이다.
   - `JoranConfigurator#sanityCheck`가 실행하는 `IfNestedWithinSecondPhaseElementSC`는 2단계 요소 내부에 `<if>`가 중첩된 경우 `<if> elements cannot be nested within an <appender>, <logger> or <root> element` 경고를 발생시킨다([logback.qos.ch/codes.html#nested_if_element](https://logback.qos.ch/codes.html#nested_if_element)).
   - 반대로 `<then>`/`<else>` 내부에 또 다른 `<condition>`+`<if>`를 중첩하는 것은 같은 1단계이므로 경고 없이 정상 동작한다(아래 실증 시나리오 6b 확인).

### 1.4 프로퍼티 조회 우선순위 및 대소문자 주의

- `PropertyConditionBase`는 `OptionHelper.propertyLookup(key, localPropertyContainer, getContext())`를 호출하며 조회 순서는 **① 로컬 프로퍼티(`ModelInterpretationContext`, `<springProperty>` 기본 scope) → ② `LoggerContext` 프로퍼티(`scope="context"`) → ③ JVM 시스템 프로퍼티 → ④ OS 환경 변수**이다.
- `PropertyEqualityCondition#evaluate`와 `PropertyConditionBase#propertyEquals`는 모두 `String#equals` 기반 **대소문자 구분 비교**를 수행한다. YAML의 `true`/`false`는 Spring `Environment`가 소문자 `"true"`/`"false"`로 반환하지만, 사용자가 환경 변수로 `TRUE`를 넘길 가능성이 있다면 소문자 규약을 문서화하거나 `PropertyConditionBase`를 상속한 경량 `BooleanPropertyCondition`(`"true".equalsIgnoreCase(p(key))`)을 고려할 수 있다.

---

## 2. 조건부 Appender on/off 패턴 비교

Spring Boot `4.2.1` + Logback `1.6.x`에서 추가 외부 의존성 없이 4개 축(콘솔, 일반 파일, 경고 파일, OTel)을 독립적으로 on/off하는 5가지 후보를 비교했다.

| 패턴 | 추가 의존성 | 독립적 4축 boolean 토글 | 파일 `off` 시 빈 파일/디렉터리 미생성 | 유지보수성·테스트 용이성 | 판정 |
|---|---|---|---|---|---|
| **① `<springProperty>` + 최상위 `<condition>` + `<if>` (다중 `<root>`)** | 없음 | **가능** (각 축 독립 프로퍼티 바인딩) | **보장** (Phase 1 `deepMarkAsSkipped()`로 인스턴스화·`start()` 완전 생략) | **우수** (선언적 XML 유지, `LogbackLoggingSystem` / `@SpringBootTest`로 즉시 검증) | **채택 권장** |
| ② `<springProfile>` | 없음 | **부적합** (프로파일 조합 폭발: `console-on,file-on,otel-off` 등) | 가능 (`SpringProfileModelHandler#handle`이 Phase 1에서 `deepMarkAsSkipped()` 호출) | 보통 (운영자가 프로퍼티 대신 프로파일을 조합해야 함) | 비권장 |
| ③ 필터 기반 (`ThresholdFilter=OFF` / `DenyAllFilter` / `logging.console.enabled`) | 없음 | 가능 | **실패 (치명적)** — `RollingFileAppender.start()`가 기동 시 빈 파일·디렉터리 생성 | 콘솔에만 무해, 파일 Appender에는 부적합 | **파일에 사용 금지** |
| ④ 커스텀 `PropertyDefiner` 단독 | 없음 | 단독 불가 (문자열 값 생성 전용; 분기에는 여전히 `<condition>`+`<if>` 필요) | 단독 무관 | 값 정규화·파생 보조용으로만 유효 | 보조 수단 |
| ⑤ Java `LoggerContext` 커스터마이저 / `ApplicationListener` | 없음 | 가능 | XML에서 `<appender>`를 선언한 뒤 Java에서 detach하면 **이미 파일 생성됨**. 막으려면 Appender 전체를 Java로 생성해야 함 | **낮음** (`DefaultLogbackConfiguration` 재구현 수준 보일러플레이트, XML 가독성·외부 오버라이드 상실, 테스트 컨텍스트 재초기화 시 생명주기 관리 복잡) | 비권장 |

### 왜 다중 `<root>` 요소가 안전하게 동작하는가?

`logback-classic-1.6.8.jar`의 `RootLoggerModelHandler#handle` 및 전체 `SanityChecker` 목록(`AppenderWithinAppenderSanityChecker`, `IfNestedWithinSecondPhaseElementSC`)을 직접 검증한 결과:
- `RootLoggerModelHandler#handle`은 매번 싱글턴 루트 로거(`loggerContext.getLogger(Logger.ROOT_LOGGER_NAME)`)를 조회해 스택에 올린다.
- `level` 속성이 비어 있는 추가 `<root>` 요소(`<root><appender-ref ref="file"/></root>`)는 기존 루트 레벨을 덮어쓰지 않고(`if (!OptionHelper.isNullOrEmptyOrAllSpaces(levelStr))`) 자식 `<appender-ref>`만 루트 로거에 추가 부착한다.
- Logback `1.6.x`에는 다중 `<root>` 선언에 대한 경고나 `SanityChecker` 제약이 없으며, 이후 `LoggingApplicationListener#initializeFinalLoggingLevels`가 `logging.level.root` 프로퍼티를 최종 적용한다.

---

## 3. 파일 로그 `off` 시 빈 파일(`kor-bot.log`)·`log/` 디렉터리 미생성 보장 분석

### 3.1 `RollingFileAppender`가 디스크에 파일·디렉터리를 생성하는 정확한 시점

`logback-core-1.6.8.jar` 소스 추적 결과:
1. `RollingFileAppender#start()` → `super.start()` 호출
2. `FileAppender#start()` → `getFile() != null`이면 즉시 `openFile(getFile())` 호출
3. `FileAppender#openFile(String file_name)`:
   ```java
   File file = new File(file_name);
   boolean result = FileUtil.createMissingParentDirectories(file);
   ResilientFileOutputStream resilientFos = new ResilientFileOutputStream(file, append, bufferSize.getSize());
   ```
- 즉, **로그 이벤트가 단 한 건도 출력되지 않아도** `RollingFileAppender#start()`가 호출되는 순간 부모 디렉터리(`log/`) 생성과 0바이트 파일(`kor-bot.log`) 오픈이 즉시 완료된다.
- 따라서 `ThresholdFilter`(`level=OFF`)나 `DenyAllFilter`를 붙여도 `start()`는 정상 실행되므로 빈 파일 생성을 **절대 막을 수 없다**.

### 3.2 Logback 1.6의 3단계 처리 파이프라인과 2가지 함정

`DefaultProcessor#process(Model topModel)`는 다음 순서로 실행된다:
1. **Phase 1 (`mainTraverse`)**: `@PhaseIndicator`가 없는 1단계 모델(`SpringPropertyModel`, `DefineModel`, `ByPropertiesConditionModel`, `IfModel`, `ThenModel`, `ElseModel`) 처리. 조건이 거짓이면 `ThenModelHandler`가 `thenModel.deepMarkAsSkipped()`를 호출해 하위 모델 전체에 `skipped = true`를 표시한다.
2. **의존성 분석 (`analyseDependencies`)**:
   - `AppenderDeclarationAnalyser`: `skipped == false`인 `AppenderModel`의 이름을 선언 집합에 등록.
   - `AppenderRefDependencyAnalyser`: `skipped == false`인 `RootLoggerModel`/`LoggerModel`/`AppenderModel` 아래의 모든 `AppenderRefModel`을 재귀 수집해 의존성 등록.
3. **Phase 2 (`secondPhaseTraverse`)**:
   - `AppenderModelHandler#handle`: `!mic.hasDependers(appenderName)`이면 경고(`Appender named [...] not referenced. Skipping further processing.`)를 남기고 인스턴스화를 건너뛴다. 의존자가 있으면 인스턴스화 후 `postHandle`에서 `((LifeCycle) appender).start()`를 호출한다.

이 구조 때문에 **흔한 실수 2가지**가 발생한다:
- **함정 A (`<if>`를 `<root>` 안에 중첩)**: `RootLoggerModel`은 Phase 2이므로 Phase 1 `mainTraverse`가 `<root>` 내부로 진입하지 않는다(`FilterReply.DENY`). 그 결과 `<if>`가 평가되기 전에 `analyseDependencies`의 `AppenderRefDependencyAnalyser`가 `<root>` 하위의 `<appender-ref ref="file"/>`를 무조건 수집해 의존성으로 등록한다. 이어서 Phase 2에서 `AppenderModelHandler`가 `file`에 의존자가 있다고 판단해 **`RollingFileAppender`를 기동하고 빈 `kor-bot.log`를 생성**해 버린다(동시에 `IfNestedWithinSecondPhaseElementSC` 경고 3건 발생).
- **함정 B (`<appender>`만 `<if>`로 감싸고 `<root>`에 `<appender-ref ref="file"/>`를 그대로 둠)**: 파일은 생성되지 않으나 `AppenderRefModelHandler`가 `Appender named [file] could not be found. Skipping attachment` 경고를 매 기동마다 출력한다.

### 3.3 완전 보장 조건 (Zero File, Zero Warning)

```xml
<condition class="ch.qos.logback.core.boolex.PropertyEqualityCondition">
  <key>FILE_ENABLED</key>
  <value>true</value>
</condition>
<if>
  <then>
    <appender name="file" class="ch.qos.logback.core.rolling.RollingFileAppender">
      ...
    </appender>
    <root>
      <appender-ref ref="file"/>
    </root>
  </then>
</if>
```
- `FILE_ENABLED != "true"`일 때 Phase 1에서 `thenModel.deepMarkAsSkipped()`가 `AppenderModel`, `RootLoggerModel`, `AppenderRefModel` 전부에 `skipped = true`를 설정한다.
- 결과: `analyseDependencies`와 Phase 2가 해당 서브트리를 완전히 통과하므로 **인스턴스화 0회, `start()` 0회, 디스크 I/O 0회, Logback WARN/ERROR 0건**이 보장된다.

---

## 4. 파일 롤링 프로퍼티 바인딩 (`SizeAndTimeBasedRollingPolicy`)

### 4.1 바인딩 경로 2종 비교

| 경로 | 프로퍼티 소스 | 메커니즘 | 장점·주의점 |
|---|---|---|---|
| **A. Spring Boot 내장 롤링 프로퍼티** | `logging.file.name`, `logging.file.path`, `logging.logback.rollingpolicy.{file-name-pattern, clean-history-on-start, max-file-size, total-size-cap, max-history}` | `LogbackLoggingSystemProperties#applyRollingPolicyProperties`가 `LOGBACK_ROLLINGPOLICY_*` 시스템 프로퍼티로 변환 (`DataSize` → 바이트 문자열 자동 변환, `FileSize.valueOf` 폴백 포함) | `50B` 같은 Spring `DataSize` 표기도 허용. 단, 단일 `FILE` Appender 기준 설계라 `file` / `file-warn` 2개 파일에 각각 다른 용량(`50MB` vs `500MB`)을 주기 어려움 |
| **B. 커스텀 프로퍼티 + `<springProperty>`** | 예: `korbot.logging.file.*` 등 앱 전용 키 | `SpringBootJoranConfigurator`의 `SpringPropertyModelHandler`가 `environment.getProperty(source, defaultValue)`로 직접 조회해 Logback 로컬/컨텍스트 프로퍼티에 주입 | `file` / `file-warn` / `console` / `otel` 등 앱별·Appender별 세밀한 스키마 설계 가능. Logback `FileSize.valueOf()` 형식을 직접 따라야 함 |

### 4.2 `<springProperty>` 평가 순서·스코프·기본값 규칙

`SpringBootJoranConfigurator.java` 및 `SpringPropertyModelHandler.java` (Spring Boot `4.2.1`) 직접 검증 결과:
1. **배치 위치 제약**: `ElementSelector("configuration/springProperty")`로 등록되어 있으므로 `<configuration>` 직계 자식(또는 투명 경로인 `if`/`then`/`else`/`springProfile` 내부)에만 선언할 수 있다.
2. **평가 순서**: `SpringPropertyModel`은 Phase 1 모델이며 문서 순서대로 평가된다. 따라서 이를 참조하는 `<condition>`, `<property>`, `<appender>`보다 **반드시 XML 상단에 먼저 선언**해야 한다.
3. **`scope` 선택**:
   - 생략 시 기본값은 `Scope.LOCAL`(`ActionUtil#stringToScope(null)` → `LOCAL`). `ModelInterpretationContext`에 저장되며 `<condition>`(`PropertyConditionBase` 1순위 조회)과 `${...}` 치환 모두에서 즉시 읽힌다.
   - `scope="context"`는 설정 완료 후 런타임에 `LoggerContext#getProperty`나 패턴 `%property{...}`에서 참조해야 할 때만 필요하며, 일반 토글/롤링 설정에는 `scope="local"`이 컨텍스트 오염 없이 깔끔하다.
4. **`defaultValue` 명시 필수**: `SpringPropertyAction`은 XML에 `defaultValue` 속성이 없으면 `null`을 전달하므로, Spring 프로퍼티 미설정 시 값이 `null`이 되어 `${VAR}`가 `VAR_IS_UNDEFINED`로 치환된다. 모든 `<springProperty>`에 반드시 `defaultValue="..."`를 지정해야 한다.
5. **플레이스홀더 구분자 구분**:
   - `application.yml` 내부(Spring 치환): `${ENV_VAR:default}` (`:` 사용)
   - `logback-spring.xml` 내부(Logback 치환): `${LOGBACK_VAR:-default}` (`:-` 사용, `OptionHelper.DELIM_DEFAULT = ":-"`; Spring Boot 기본 템플릿 `file-appender.xml`도 `${LOGBACK_ROLLINGPOLICY_MAX_FILE_SIZE:-10MB}` 형식 사용)

### 4.3 `SizeAndTimeBasedRollingPolicy` 필수 제약 (Logback 1.6.x 소스 기준)

`RollingFileAppender.java`, `SizeAndTimeBasedRollingPolicy.java`, `TimeBasedRollingPolicy.java`, `FileSize.java` 직접 검증 결과:

| 항목 | 제약 및 동작 | 근거 |
|---|---|---|
| `<file>` 위치 | 반드시 `<rollingPolicy>` **이전**에 선언해야 함 (`rollingPolicy != null`이면 `addError("File property must be set before any triggeringPolicy or rollingPolicy properties")`) | `RollingFileAppender#setFile` |
| `<fileNamePattern>` | 날짜 토큰(`%d{yyyy-MM-dd}`)과 정수 인덱스 토큰(`%i`)을 **모두** 포함해야 함. 누락 시 기동 실패(`IllegalStateException`) | `TimeBasedRollingPolicy#start` |
| `<maxFileSize>` | **필수(mandatory)**. 미설정 시 `addError("maxFileSize property is mandatory.")`로 정책 시작 실패 → `LogbackLoggingSystem#reportConfigurationErrorsIfNecessary`가 앱 기동 자체를 `IllegalStateException`으로 중단 | `SizeAndTimeBasedRollingPolicy#start`, `LogbackLoggingSystem#reportConfigurationErrorsIfNecessary` |
| `<maxHistory>` & `<totalSizeCap>` | `maxHistory` 기본값은 `0`(`UNBOUNDED_HISTORY`). **`maxHistory == 0`이면 `totalSizeCap`을 설정해도 경고와 함께 무시됨**(`'maxHistory' is not set, ignoring 'totalSizeCap' option`). 또한 `totalSizeCap < maxFileSize / 20`이면 경고 출력 | `TimeBasedRollingPolicy#start`, `SizeAndTimeBasedRollingPolicy#start` |
| `FileSize` 문법 | 정규식 `([0-9]+)\s*(|kb|mb|gb)s?` (대소문자 무시). `50MB`, `1GB`, `500KB`, `0`, 바이트 정수(`52428800`) 허용. **`50B`, `50MiB`는 `IllegalArgumentException` 발생** | `ch.qos.logback.core.util.FileSize#valueOf` |

---

## 5. 기존 저장소 구성 요소와의 호환성 분석

### 5.1 `TimeZoneDefiner` (`<define class="...TimeZoneDefiner" name="TIMEZONE"/>`)

- **초기화 타이밍 (`LogbackLoggingSystem` 2단계 초기화)**:
  1. `LoggingApplicationListener#onApplicationStartingEvent` → `LogbackLoggingSystem#beforeInitialize()`: `SUPPRESS_ALL_FILTER` 설치 및 JUL 브리지 구성. `logback-spring.xml`은 Logback 표준 자동 탐색 목록(`logback-test.groovy`, `logback-test.xml`, `logback.groovy`, `logback.xml`)에 **포함되지 않으므로** 이 단계에서는 파싱되지 않는다(`LogbackLoggingSystem#getStandardConfigLocations`).
  2. `LoggingApplicationListener#onApplicationEnvironmentPreparedEvent` → `LogbackLoggingSystem#initialize()` → `AbstractLoggingSystem#getSpringInitializationConfig()`가 `classpath:logback-spring.xml`을 발견 → `SpringBootJoranConfigurator#doConfigure(url)` 실행.
- **실행 단계**: `DefineModel`은 Phase 1 모델이며 `TimeZoneDefiner`는 외부 Spring 빈 없이 `TimeZone.getDefault().getID()`만 반환하므로, 클래스패스 `logback-spring.xml` 최상단에서 `<springProperty>`와 함께 문제없이 1회 실행된다.
- **필수 수정 사항 — `scan="true"` 제거**:
  - 현재 `runtime/cfg/logback-spring.xml`의 `<configuration scan="true" scanPeriod="30 seconds">`는 **`<springProperty>` / `<springProfile>`과 호환되지 않는다**([Spring Boot Reference — Logback Extensions](https://docs.spring.io/spring-boot/reference/features/logging.html)).
  - `logback-classic-1.6.8.jar`의 `ReconfigureOnChangeTask#performXMLConfiguration`은 재구성 시 `SpringBootJoranConfigurator`가 아닌 일반 `new JoranConfigurator()`를 생성하므로, 재로딩 시 `<springProperty>` 처리 규칙이 없어 실패한다.
  - 게다가 `classpath:logback-spring.xml`(JAR 내부 리소스)은 로컬 감시 파일이 아니므로 `ConfigurationModelHandlerFull#scheduleReconfigureOnChangeTask`가 `Missing watchable .xml or .properties files.` 경고를 출력한다.
  - 또한 현재 `build-logic/conventions/src/main/kotlin/boot-conventions.gradle.kts`에 남아 있는 Jib JVM 플래그 `-Dlogging.config=file:./cfg/logback-spring.xml`이 존재하면 `classpath:logback-spring.xml`보다 우선 적용되므로(외부 파일이 없을 경우 기동 실패), 내장 `logback-spring.xml` 전환 시 함께 정리가 필요하다.

### 5.2 `OpenTelemetryAppender` + `OpenTelemetryAppenderInstaller`

`opentelemetry-logback-appender-1.0:2.34.0-alpha`의 `OpenTelemetryAppender.java`와 Spring Boot `4.2.1`의 `OpenTelemetrySdkAutoConfiguration.java` / `OnEnabledLoggingExportCondition.java`를 직접 검증한 결과:

1. **OTel Appender `off` 시 `OpenTelemetryAppenderInstaller` 안전성**:
   - `OpenTelemetryAppender.install(openTelemetry)`는 `LoggerContext#getLoggerList()`의 모든 로거에 부착된 Appender를 순회하며 `appender instanceof OpenTelemetryAppender`인 인스턴스에만 `setOpenTelemetry(openTelemetry)`를 호출한다.
   - `<condition>` + `<if>`로 `<appender name="otel">`이 비활성화되면 순회 대상이 0건이므로 **예외나 경고 없이 완전히 안전한 no-op**으로 종료된다.
2. **Spring `OpenTelemetry` 빈 주입 안전성**:
   - `management.opentelemetry.enabled=false`로 설정하더라도 `OpenTelemetrySdkAutoConfiguration#disabledOpenTelemetrySdk`가 비활성 `OpenTelemetrySdk` 빈을 등록한다. 따라서 `OpenTelemetryAppenderInstaller#openTelemetryAppenderInstaller(OpenTelemetry)`가 `NoSuchBeanDefinitionException`으로 실패하지 않는다.
3. **OTel 로깅 2계층 제어 구분**:
   - **Logback 브리지 계층 (`otel` Appender on/off)**: Appender를 끄면 Logback 이벤트가 `OpenTelemetryAppender`(및 기동 초기 최대 1,000건을 버퍼링하는 `eventsToReplay` 큐)로 아예 전달되지 않는다.
   - **Spring Boot OTLP 익스포트 계층**: `management.logging.export.otlp.enabled` / `management.logging.export.enabled` (`OnEnabledLoggingExportCondition`) 및 `management.opentelemetry.enabled` (`ConditionalOnEnabledOpenTelemetry`)가 OTLP `LogRecordExporter` 빈 생성 여부를 제어한다.
4. **부수 발견 (`@Deprecated` 속성)**:
   - 현재 `runtime/cfg/logback-spring.xml`의 `<captureMdcAttributes>*</captureMdcAttributes>`는 `2.34.0-alpha`에서 `@Deprecated`이며 기동 시 Logback `WARN`을 출력한다(`OpenTelemetryAppender#resolveMdcAttributes`). 내장 `logback-spring.xml` 작성 시 **`<mdcAttributesIncluded>*</mdcAttributesIncluded>`** 로 교체하면 경고가 제거된다.

### 5.3 Spring Boot 4.2.1 `logging.structured.format.console: ecs` vs 커스텀 `logback-spring.xml`

`LogbackLoggingSystem.java`, `DefaultLogbackConfiguration.java`, `LoggingSystemProperties.java`, `StructuredLogEncoder.java`, `structured-console-appender.xml` 직접 검증 결과:

1. **현재 동작 (충돌이 아니라 조용한 무시)**:
   - 커스텀 `logback-spring.xml`이 없으면 `LogbackLoggingSystem#loadDefaults()` → `DefaultLogbackConfiguration#createEncoder()`가 `CONSOLE_LOG_STRUCTURED_FORMAT` 시스템 프로퍼티(`logging.structured.format.console`에서 자동 복사)를 읽어 값이 비어 있지 않으면 `StructuredLogEncoder`, 비어 있으면 `PatternLayoutEncoder`를 선택한다.
   - 커스텀 `logback-spring.xml`이 존재하면 `LogbackLoggingSystem#loadConfiguration()`이 실행되고 `DefaultLogbackConfiguration`은 **건너뛴다**. 이때 `LoggingSystemProperties`는 여전히 `CONSOLE_LOG_STRUCTURED_FORMAT=ecs` 시스템 프로퍼티를 설정하지만, 현재 `runtime/cfg/logback-spring.xml`의 `console` Appender가 일반 `<encoder><Pattern>...</Pattern></encoder>`를 하드코딩하고 있어 **`runtime/cfg/application.yml`의 `logging.structured.format.console: ecs`는 현재 전혀 적용되지 않고 있다.**
2. **커스텀 `logback-spring.xml`에서 ECS와 패턴 콘솔을 모두 지원하는 공식 방법**:
   - `LogbackLoggingSystem#loadConfiguration()`은 `SpringBootJoranConfigurator#doConfigure()` 실행 직전에 `loggerContext.putObject(Environment.class.getName(), environment)`를 미리 등록한다(`putInitializationContextObjects`).
   - `org.springframework.boot.logging.logback.StructuredLogEncoder#start()`는 바로 그 `LoggerContext` 객체에서 `Environment`를 읽어 `ecs` / `logstash` / `gelf` 포맷터를 초기화한다.
   - 따라서 커스텀 `logback-spring.xml`에서도 `<springProperty>`로 `logging.structured.format.console`을 읽고 `ExpressionPropertyCondition`으로 분기하면, `ecs` 설정 시 `StructuredLogEncoder`, 미설정 시 커스텀 `PatternLayoutEncoder`(기존 `TimeZoneDefiner` 패턴 유지)를 0-warning으로 전환할 수 있다.

---

## 6. 실증 검증 결과 (Spring Boot `4.2.1` + Logback `1.6.8` 직접 실행)

Gradle 캐시의 실제 런타임 JAR(`spring-boot-4.2.1.jar`, `logback-core-1.6.8.jar`, `logback-classic-1.6.8.jar`)로 `LogbackLoggingSystem`을 직접 구동해 6개 시나리오를 실증 검증했다.

| 시나리오 | 설정 요지 | ROOT 부착 Appender | `log/` 및 `kor-bot.log` 생성 여부 | `StatusManager` WARN/ERROR |
|---|---|---|---|---|
| **1. 최상위 `<if>`, 파일 `off`** | `console=true`, `file=false` | `[console:ConsoleAppender[PatternLayoutEncoder]]` | **`false` (미생성)** | **0건** |
| **2. 최상위 `<if>`, 파일 `on`** | `console=false`, `file=true`, `max-history=14` | `[file:RollingFileAppender[maxHistory=14]]` | `true` (`[kor-bot.log]`) | **0건** |
| **3. 필터 기반 `off` (반례)** | `RollingFileAppender` + `ThresholdFilter(OFF)` | `[file:RollingFileAppender]` | **`true` (`[kor-bot.log]` 빈 파일 생성됨)** | 0건 |
| **4. `<root>` 내부 `<if>` 중첩 (반례)** | `file=false`이나 `<root>` 안에 `<if>` 배치 | `[]` | **`true` (`[kor-bot.log]` 빈 파일 생성됨)** | **WARN 3건** (`IfNestedWithinSecondPhaseElementSC`) |
| **5. 구 Janino `<if condition="...">`** | `file=true`, `condition='property(...)'` | `[]` (**양쪽 분기 모두 스킵됨**) | `false` | **WARN 2건** (`conditionAttributeDeprecation`) |
| **6a. 콘솔 `on` + `ecs`** | `console=true`, `logging.structured.format.console=ecs` | `[console:ConsoleAppender[StructuredLogEncoder]]` | `false` | **0건** |
| **6b. 콘솔 `on` + 포맷 미지정** | `console=true`, `logging.structured.format.console` 미설정 | `[console:ConsoleAppender[PatternLayoutEncoder]]` | `false` | **0건** |
| **6c. 콘솔 `off` + `ecs`** | `console=false`, `logging.structured.format.console=ecs` | `[]` | `false` | **0건** |

---

## 7. 권장 `classpath:logback-spring.xml` 기준 패턴 (참고 청사진)

실제 프로퍼티 키 이름과 기본값은 별도 설계/구현 티켓에서 확정하되, Logback `1.6.x` + Spring Boot `4.2.1`에서 검증된 구조 패턴은 다음과 같다.

```xml
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
  <!-- scan="true" 금지: <springProperty>와 비호환이며 클래스패스 리소스는 감시 불가 -->
  <define class="org.specter.converter.configuration.logging.TimeZoneDefiner" name="TIMEZONE"/>

  <!-- 1단계(Phase 1) 최상단에서 모든 Spring 프로퍼티를 defaultValue와 함께 바인딩 -->
  <springProperty scope="local" name="CONSOLE_ENABLED" source="app.logging.console.enabled" defaultValue="true"/>
  <springProperty scope="local" name="CONSOLE_STRUCTURED_FORMAT" source="logging.structured.format.console" defaultValue=""/>

  <springProperty scope="local" name="FILE_ENABLED" source="app.logging.file.enabled" defaultValue="false"/>
  <springProperty scope="local" name="FILE_PATH" source="app.logging.file.path" defaultValue="log/kor-bot.log"/>
  <springProperty scope="local" name="FILE_PATTERN" source="app.logging.file.pattern" defaultValue="log/kor-bot.%d{yyyy-MM-dd}.%i.gz"/>
  <springProperty scope="local" name="FILE_MAX_SIZE" source="app.logging.file.max-file-size" defaultValue="50MB"/>
  <springProperty scope="local" name="FILE_TOTAL_CAP" source="app.logging.file.total-size-cap" defaultValue="1GB"/>
  <springProperty scope="local" name="FILE_MAX_HISTORY" source="app.logging.file.max-history" defaultValue="30"/>

  <springProperty scope="local" name="OTEL_ENABLED" source="app.logging.otel.enabled" defaultValue="false"/>

  <!-- 기본 ROOT 레벨(logging.level.root가 이후 최종 덮어씀) -->
  <root level="INFO"/>

  <!-- 콘솔 Appender: structured format 지정 시 StructuredLogEncoder, 미지정 시 커스텀 패턴 -->
  <condition class="ch.qos.logback.core.boolex.ExpressionPropertyCondition">
    <expression>propertyEquals("CONSOLE_ENABLED", "true") &amp;&amp; !propertyEquals("CONSOLE_STRUCTURED_FORMAT", "")</expression>
  </condition>
  <if>
    <then>
      <appender name="console" class="ch.qos.logback.core.ConsoleAppender">
        <encoder class="org.springframework.boot.logging.logback.StructuredLogEncoder">
          <format>${CONSOLE_STRUCTURED_FORMAT}</format>
          <charset>UTF-8</charset>
        </encoder>
      </appender>
      <root><appender-ref ref="console"/></root>
    </then>
    <else>
      <condition class="ch.qos.logback.core.boolex.PropertyEqualityCondition">
        <key>CONSOLE_ENABLED</key>
        <value>true</value>
      </condition>
      <if>
        <then>
          <appender name="console" class="ch.qos.logback.core.ConsoleAppender">
            <encoder>
              <pattern>%date{ISO8601} ${TIMEZONE:-UNDEFINED} %highlight(%-6level) --- [%20.20t] %cyan(%20.20logger{16}:%-3line) : %msg %kvp{NONE}%n</pattern>
              <charset>UTF-8</charset>
            </encoder>
          </appender>
          <root><appender-ref ref="console"/></root>
        </then>
      </if>
    </else>
  </if>

  <!-- 파일 Appender: off일 때 선언과 참조 모두 스킵되어 디스크 파일/디렉터리 미생성 -->
  <condition class="ch.qos.logback.core.boolex.PropertyEqualityCondition">
    <key>FILE_ENABLED</key>
    <value>true</value>
  </condition>
  <if>
    <then>
      <appender name="file" class="ch.qos.logback.core.rolling.RollingFileAppender">
        <file>${FILE_PATH}</file>
        <encoder>
          <pattern>%date{ISO8601} ${TIMEZONE:-UNDEFINED} %5p --- [%-15.15t] %30.30logger{16}:%-3line : %m %kvp{NONE}%n%ex{full}</pattern>
          <charset>UTF-8</charset>
        </encoder>
        <rollingPolicy class="ch.qos.logback.core.rolling.SizeAndTimeBasedRollingPolicy">
          <fileNamePattern>${FILE_PATTERN}</fileNamePattern>
          <cleanHistoryOnStart>false</cleanHistoryOnStart>
          <maxFileSize>${FILE_MAX_SIZE}</maxFileSize>
          <totalSizeCap>${FILE_TOTAL_CAP}</totalSizeCap>
          <maxHistory>${FILE_MAX_HISTORY}</maxHistory>
        </rollingPolicy>
      </appender>
      <root><appender-ref ref="file"/></root>
    </then>
  </if>

  <!-- OTel Appender: off일 때 OpenTelemetryAppenderInstaller.install()은 안전한 no-op -->
  <condition class="ch.qos.logback.core.boolex.PropertyEqualityCondition">
    <key>OTEL_ENABLED</key>
    <value>true</value>
  </condition>
  <if>
    <then>
      <appender name="otel" class="io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender">
        <captureExperimentalAttributes>true</captureExperimentalAttributes>
        <mdcAttributesIncluded>*</mdcAttributesIncluded>
      </appender>
      <root><appender-ref ref="otel"/></root>
    </then>
  </if>
</configuration>
```

---

## 8. 1차 출처 목록

- **Logback 공식 문서 및 릴리스 노트**
  - Logback News (1.5.20 `<condition>` 도입, 1.5.37 Janino 조건 평가 제거, 1.6.8–1.6.10 릴리스 노트): https://logback.qos.ch/news.html
  - Logback Configuration — Conditional processing: https://logback.qos.ch/manual/configuration.html#conditional
  - Logback Codes — `#conditionAttributeDeprecation`, `#nested_if_element`: https://logback.qos.ch/codes.html#conditionAttributeDeprecation , https://logback.qos.ch/codes.html#nested_if_element
  - Logback Rolling Appenders (`TimeBasedRollingPolicy` / `SizeAndTimeBasedRollingPolicy`): https://logback.qos.ch/manual/appenders-rolling.html#TimeBasedRollingPolicy
  - GitHub `qos-ch/logback` Releases `v_1.6.9` / `v_1.6.10`: https://github.com/qos-ch/logback/releases/tag/v_1.6.10
- **Logback `1.6.8` 실제 배포 소스 (`logback-core-1.6.8-sources.jar`, `logback-classic-1.6.8-sources.jar`)**
  - `ch.qos.logback.core.boolex.{PropertyCondition, PropertyConditionBase, PropertyEqualityCondition, IsPropertyDefinedCondition, IsPropertyNullCondition, ExpressionPropertyCondition}`
  - `ch.qos.logback.core.model.processor.conditional.{ByPropertiesConditionModelHandler, IfModelHandler, ThenModelHandler, ElseModelHandler}`
  - `ch.qos.logback.core.model.processor.{DefaultProcessor, AppenderModelHandler, AppenderRefModelHandler, AppenderRefDependencyAnalyser, AppenderDeclarationAnalyser, DefineModelHandler}`
  - `ch.qos.logback.core.{FileAppender, rolling.RollingFileAppender, rolling.SizeAndTimeBasedRollingPolicy, rolling.TimeBasedRollingPolicy, util.FileSize, util.OptionHelper, joran.action.ActionUtil}`
  - `ch.qos.logback.classic.{joran.JoranConfigurator, joran.ReconfigureOnChangeTask, joran.sanity.IfNestedWithinSecondPhaseElementSC, model.RootLoggerModel, model.processor.RootLoggerModelHandler, model.processor.ConfigurationModelHandlerFull}`
- **Spring Boot `4.2.1` 공식 문서 및 실제 배포 소스 (`spring-boot-4.2.1-sources.jar`, `spring-boot-opentelemetry-4.2.1-sources.jar`)**
  - Spring Boot Reference — Logging (Logback Extensions, Custom Log Configuration, Structured Logging): https://docs.spring.io/spring-boot/reference/features/logging.html
  - `org.springframework.boot.logging.logback.{LogbackLoggingSystem, SpringBootJoranConfigurator, SpringPropertyAction, SpringPropertyModel, SpringPropertyModelHandler, SpringProfileModelHandler, SpringProfileIfNestedWithinSecondPhaseElementSanityChecker, DefaultLogbackConfiguration, LogbackLoggingSystemProperties, RollingPolicySystemProperty, StructuredLogEncoder}`
  - `org.springframework.boot.logging.{AbstractLoggingSystem, LoggingSystemProperties, LoggingSystemProperty, LogFile}`
  - `org.springframework.boot.context.logging.LoggingApplicationListener`
  - `org.springframework.boot.opentelemetry.autoconfigure.{OpenTelemetrySdkAutoConfiguration, ConditionalOnEnabledOpenTelemetry}`
  - `org.springframework.boot.opentelemetry.autoconfigure.logging.{OpenTelemetryLoggingAutoConfiguration, OnEnabledLoggingExportCondition}`
- **OpenTelemetry Instrumentation `2.34.0-alpha` 배포 소스 (`opentelemetry-logback-appender-1.0-2.34.0-alpha-sources.jar`)**
  - `io.opentelemetry.instrumentation.logback.appender.v1_0.OpenTelemetryAppender` (`install`, `forEachAppender`, `start`, `resolveMdcAttributes`)
- **저장소 내부 파일**
  - `gradle/libs.versions.toml`
  - `build-logic/conventions/src/main/kotlin/boot-conventions.gradle.kts`
  - `runtime/cfg/logback-spring.xml`
  - `runtime/cfg/application.yml`
  - `korConverter/configuration/src/main/java/org/specter/converter/configuration/logging/TimeZoneDefiner.java`
  - `korConverter/configuration/src/main/java/org/specter/converter/configuration/logging/OpenTelemetryAppenderInstaller.java`
