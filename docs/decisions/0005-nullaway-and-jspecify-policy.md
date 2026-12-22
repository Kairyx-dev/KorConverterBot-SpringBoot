# ADR-0005: 전 모듈 NullAway 빌드 게이트 및 JSpecify 컴파일 전용 허용

## Status
Accepted

## Context
[ADR-0004](0004-build-logic-convention-plugins.md)에서 무행위변경 계약에 따라 그대로 이관한
`build-logic/conventions/src/main/kotlin/java-conventions.gradle.kts`의
`option("NullAway:AnnotatedPackages", "com.uber")`는 NullAway 문서 예시값 그대로여서
자사 패키지(`org.specter.converter.*`)를 전혀 검사하지 못했다(이슈 `#67`).
또한 `error("NullAway")`가 선언되지 않아 NullAway의 `@BugPattern` 기본 심각도(`WARNING`)로만
동작하는 상태였다.

한편 기존 문서 계약(`AGENTS.md` 및 각 `package-info.java`)은 `:domain`·`:application`의
순수 DDD 무의존 원칙 아래 `org.jspecify.*`까지 일괄 금지하고 Adapter·Configuration 계층에서만
허용해 왔다. 그러나 `org.jspecify:jspecify`는 실행 로직과 추이 의존성이 없는 3 KB 표준 타입
어노테이션 스펙(`@NullMarked`, `@NullUnmarked`, `@Nullable`, `@NonNull`)이며, `:domain`·`:application`
(프로덕션 소스의 62%)을 계속 제외하면 도메인 내부의 nullable 계약뿐 아니라 Adapter·Configuration과
Application 포트(`*UseCase`, DTO, `*Port`) 경계 전체에서 NullAway 검증이 단절된다.

검토한 대안은 다음과 같다.

1. **`OnlyNullMarked=true` + `:domain`·`:application` JSpecify 금지 유지**:
   `:domain`·`:application` 소스에서 `java.*` 외 `import` 0줄이라는 형식적 순수성은 지키지만,
   프로덕션 코드의 62%와 헥사고날 포트 경계가 정적 null 검사 사각지대로 남는다.
2. **`AnnotatedPackages`를 `adapter`·`configuration` 패키지로 한정**:
   `@NullMarked` 누락 위험은 없지만 NullAway 전용 설정이라 IDE·Spring Framework 7의
   JSpecify `@NullMarked` 표준과 어긋나고, 신규 패키지 추가와 jOOQ 생성 패키지 제외를
   빌드 스크립트에 수동 동기화해야 한다.
3. **`OnlyNullMarked=true` + 전 모듈 `compileOnly` JSpecify 허용 (채택)**:
   `:domain`·`:application`의 런타임 무의존성을 유지하면서 전 모듈과 헥사고날 포트 경계 전체의
   정적 null 안전성을 JSpecify 표준 방식으로 확보한다.

## Decision
전 6개 모듈의 프로덕션 코드에 JSpecify 기반 NullAway 정적 null 검사를 컴파일 빌드 게이트로 활성화한다.

- **NullAway 컴파일 옵션 (`java-conventions.gradle.kts`)**:
  - `option("NullAway:AnnotatedPackages", "com.uber")`를 제거하고
    `option("NullAway:OnlyNullMarked", "true")`와 `option("NullAway:JSpecifyMode", "true")`를 설정한다.
  - 프로덕션 컴파일(`compileJava`)에서 `error("NullAway")`로 승격해 위반 시 빌드를 즉시 실패시킨다.
  - 테스트 컴파일(`compileTestJava`)에서는 `disable("NullAway")`로 NullAway만 비활성화한다
    (의도적 `null` 경계 입력 검증·모킹 스텁의 불필요한 억제 어노테이션 방지, 일반 Error Prone 검사는 유지).
- **JSpecify 컴파일 전용 예외 허용 (`:domain`·`:application` 포함 전 모듈)**:
  - `java-conventions.gradle.kts`에 `compileOnly(libs.org.jspecify)`와
    `testCompileOnly(libs.org.jspecify)`를 일괄 선언한다.
  - `:domain`·`:application`의 순수 DDD 원칙(Spring·Jakarta·jOOQ·Jackson·로깅·Lombok·시스템 시계 금지)은
    변경하지 않으며, **오직 컴파일 타임 정적 nullability 표기용 `org.jspecify`만 예외 허용**한다.
    `compileOnly` 스코프이므로 `:domain`·`:application`의 `runtimeClasspath` 외부 의존성 0개 계약은 유지된다.
- **패키지 단위 `@NullMarked` 및 ArchUnit 회귀 방어**:
  - `:boot`를 포함한 전 6개 모듈의 모든 프로덕션 패키지(`..generated..` jOOQ 생성 패키지 제외)
    `package-info.java`에 `@NullMarked`를 선언하고, 기존 클래스 단위 중복 `@NullMarked`는 제거한다.
  - `ArchitectureTest`에 모든 프로덕션 패키지(`..generated..` 제외, `ImportOption.DoNotIncludeTests` 적용)의
    `package-info`가 `@NullMarked`를 선언하도록 강제하는 ArchUnit 규칙을 추가해 `OnlyNullMarked=true`에서
    신규 패키지가 조용히 검사에서 누락되는 위험을 차단한다.
- **기존 코드 및 런타임 가드 정리 원칙**:
  - 기존 런타임 입력 가드(`Objects.requireNonNull`, DTO 콤팩트 생성자 `null` 검사)는 정적 검사와 상호 보완
    관계이므로 그대로 유지한다.
  - `ConversionDomainService`의 `private` 헬퍼는 `Optional` 박싱이나 뮤테이션 영향 없이 `@Nullable`로
    시그니처를 명시한다.
  - `MessageListener`의 `.onErrorMap(... return null).queue()`는 JDA 관용 실패 콜백
    (`.queue(ignored -> {}, throwable -> ...)`)으로 정리하고 단위 테스트를 함께 갱신한다.

## Consequences
- Pro: 전 모듈과 헥사고날 포트 경계의 null 계약이 컴파일 빌드 게이트(`ERROR`)로 강제되며,
  `JSpecifyMode=true`로 제네릭 타입 인자의 nullability까지 검증한다.
- Pro: `compileOnly` 선언으로 `:domain`·`:application`의 `runtimeClasspath` 무의존성을 보존하고,
  어댑터·설정 모듈이 Spring Boot 4 추이 의존에 암묵적으로 기대던 구조를 제거한다.
- Pro: `package-info.java` 일괄 `@NullMarked`와 ArchUnit 규칙으로 신규 패키지 누락을 빌드 시점에
  기계적으로 차단하며, jOOQ 생성 패키지는 `@NullMarked`가 없어 별도 제외 목록 없이 자연 격리된다.
- Con: `:domain`·`:application` 소스에 `org.jspecify.annotations.*` import가 허용되므로
  "JDK(`java.*`) 외 import 0줄"이라는 형식적 순수성은 완화된다(런타임 외부 의존성 0개와 프레임워크 비의존성은 유지).
- Con: `JSpecifyMode=true` 활성화로 JDA·jOOQ·Spring 동적 프록시 등 외부 라이브러리 제네릭 경계에서
  명시적 `@Nullable` 표기나 국소 가드가 필요할 수 있다.
