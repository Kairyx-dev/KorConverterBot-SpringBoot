# KorConverterBot-SpringBoot

Discord 영타→한글 변환 봇(단일 Bounded Context). 이 파일은 루트 에이전트 지침이며, 계층·타입별 상세 설계 계약의 정본은 코드 내 JEP 467 `///` 마크다운 Javadoc과 [docs/decisions/index.md](docs/decisions/index.md)의 승인된 ADR이다.

## 원칙

- **I. 순수 DDD**: 모든 비즈니스 규칙과 불변식은 도메인 모델(Aggregate·VO·Domain Service) 안에 두며, 도메인 계층은 외부 프레임워크·로깅·시스템 시계에 의존하지 않는 순수 Java를 유지한다.
- **II. 헥사고날 & CQRS**: 모든 진입점은 Application Input Port(`*UseCase`)를 경유하고 출력은 Aggregate 3분할(`Load`·`Save`·`Query`) 및 단방향 감사 기록 포트로 분리한다. CQRS Level 1 원칙에 따라 조회 경로는 Aggregate를 거치지 않고 DTO로 직접 프로젝션한다.
- **III. 테스트가 진실**: 단위·속성 기반(jqwik)·뮤테이션(PIT)·Testcontainers 통합·ArchUnit 검증을 모두 통과해야 변경이 완료된다. 구현 세부가 아니라 공개 경계의 관찰 가능한 행위를 검증한다.
- **IV. 코드·ADR이 정본**: 상세 설계 계약의 유일한 정본은 실제 코드의 `///` 마크다운 Javadoc(Aggregate·포트·어댑터·조립 클래스·아키텍처 테스트·`package-info.java`)과 승인된 ADR이다. 한번 승인·머지된 ADR 파일은 본문과 상태 헤더를 포함해 일절 수정하지 않으며, 결정 변경 시 신규 ADR 작성(`Supersedes` 명시)과 `docs/decisions/index.md`의 상태 열 갱신(`Superseded by NNNN`)으로만 대체(Supersede)한다.

## 코드 규약

계층 의존 방향·정적 분석·포맷은 ArchUnit, Error Prone·NullAway(`ADR-0005`, 전 프로덕션 모듈 `@NullMarked` `ERROR` 게이트), Spotless(`palantir-java-format`, `ADR-0003`)가 빌드 게이트로 강제하며(Checkstyle은 `severity="warning"` 경고 전용으로 빌드 차단 없음), 위반 근거와 상세 계약은 해당 아키텍처 테스트·패키지 선언(`package-info.java`)·핵심 타입의 `///` 마크다운 Javadoc에 있다. 아래는 빌드 도구가 기계적으로 잡지 못하는 의미론적 규약이다.

- **도메인 모델**: Aggregate Root는 `private` 생성자와 정적 팩토리 `create()`(신규 생성·이벤트 등록)·`reconstitute()`(영속 복원·이벤트 미등록)를 분리하고 **1 TX = 1 Aggregate** 일관성 경계를 지킨다. Aggregate 간 참조는 객체가 아닌 식별자 VO로만 연결하며, 식별자·도메인 VO는 `record` 콤팩트 생성자에서 자체 검증하고(내부 알고리즘 인덱스 캐리어 `KrDataIndex` 제외), `:domain`·`:application`에는 Lombok을 쓰지 않는다(Domain Service는 포트/리포지토리를 주입받지 않고 필요한 모든 데이터를 매개변수로 받는다).
- **식별자·시간**: 영속 Aggregate ID는 `ADR-0001`에 따라 DB `BIGSERIAL`(`long`)과 미저장 센티널 `UNSAVED = 0L`을 사용하고, Discord 식별자는 Snowflake `long` VO(`UserId`·`ChannelId`)로 감싼다. 도메인 계층에서 `Clock`이나 `Instant.now()`를 직접 호출하지 않고, 시각 `Instant`는 Application 계층에서 주입해 전달한다.
- **예외**: 도메인 규칙 위반은 Aggregate별 `sealed class` 도메인 예외(`RuntimeException` 하위 `final` 서브타입)로 모델링한다. 입력 가드는 도메인 식별자 VO(`IllegalArgumentException`)에서 범위 오류를, 인바운드 경계 DTO 콤팩트 생성자(`IllegalArgumentException`)에서 `null`·공백 오류를, `IgnoreUser` 생성자·팩토리·메서드(`Objects.requireNonNull`)에서 참조 `null`을 즉시 차단한다.
- **Application**: 모든 Command·Query는 Input Port(`*UseCase`) 인터페이스를 거쳐야 하며(CRUD·QueryPort 직접 우회 금지), UseCase 간 직접 호출을 금지한다. Application Service는 비즈니스 분기 없이 **입력 변환 → 로드 → 도메인 위임 → 저장** 4역할만 오케스트레이션하고, Command·Query·Result DTO는 도메인 VO 없이 원시·JDK 타입만 담는 불변 `record`로 정의하되(인바운드 경계 `Command`·`Query` DTO는 필요한 입력 가드를 콤팩트 생성자에서 자체 검증), Output Port는 `Load`·`Save`·`Query` 3분할과 단방향 감사 기록 포트(`Record*Port`)로 역할 분리한다.
- **이벤트·영속**: 도메인 이벤트는 Aggregate별 `sealed interface`로 정의하고 `ADR-0001`에 부합하는 필수 5필드(`eventId`, `eventType`, `long aggregateId`, `occurredAt`, `aggregateVersion`)를 갖춘다(`UUID` 집계 ID 사용 금지). 영속 어댑터는 jOOQ만 사용하며 JPA(`jakarta.persistence.*`)를 금지하고, 조회 복원 시 반드시 `reconstitute()`를 호출한다(단순 매핑은 어댑터 내부 변환을 허용하고 복잡해지면 전용 매퍼로 분리). 변경·삭제는 `WHERE version = ?` 낙관적 락(`affected == 0` 시 `OptimisticLockException`)을 적용하고, `SavePort` 어댑터가 `pullDomainEvents()`를 수거해 별도 Outbox 없이 **동일 물리 트랜잭션 내**에서 스프링 이벤트로 동기 발행한다.
- **조립·관측·빌드**: 모듈별 빈 등록은 `@ComponentScan` 대신 `@AutoConfiguration`(`AutoConfiguration.imports`)을 사용하며, `configuration` 모듈이 UseCase를 바깥쪽 `Observation` → 안쪽 `TransactionTemplate` 동적 프록시 순서로 감싼다(조회 UseCase는 `readOnly = true` 분리, Application·Listener·Adapter 내부 트랜잭션 시작 금지). 전 6개 모듈의 프로덕션 패키지(`..generated..` 제외)는 `ADR-0005`에 따라 `package-info.java`에 JSpecify `@NullMarked`를 선언하고(`compileOnly` 스코프 예외 허용, ArchUnit으로 누락 차단) `NullAway`(`OnlyNullMarked=true`, `JSpecifyMode=true`) 컴파일 `ERROR` 게이트를 통과해야 한다. 공통 빌드 설정은 `ADR-0004`에 따라 각 모듈이 `*-conventions`(`java`·`spring`·`test`·`boot`·`coverage`) 플러그인을 명시 선언하고 `:boot`는 `java` → `spring` → `boot` 순서를 고정한다(`coverage-conventions`는 opt-in으로 `:boot` 미적용, `build-logic` 단독 구동 및 Isolated Projects 금지).
- **명명**: 책임을 모호하게 만드는 금지 접미사 `*Handler`, `*Processor`, `*Manager`, `*Helper`, `*Util`, `*VO`, `*Entity`를 사용하지 않는다. 계층별 표준 명명은 각 패키지의 `package-info.java`를 따른다.
- **주석**: 설계 계약·의존 근거는 JEP 467 `///` 마크다운 Javadoc으로 코드에 직접 기록하며, Aggregate Root에는 일관성 경계(Consistency Boundary)와 불변식(Invariants)을, 테스트에는 한글로 검증 목적을 명시한다. `///` 빈 줄 끝에 공백을 두면 `spotlessCheck`가 빌드를 실패시키고 Checkstyle(`RegexpSingleline` 후행 공백·`FileLength` 500줄 제한)도 경고를 출력하므로 빈 줄에는 공백 없이 `///`만 기재한다.

## 테스트·변경 검증

- **검증 계층**: `:domain` 순수 단위 테스트 + jqwik 속성 기반(PBT) 테스트 + PIT 뮤테이션 테스트(임계치 65%), `:adapter-persistence` Testcontainers PostgreSQL 기반 어댑터·Flyway 마이그레이션 통합 테스트, `:boot` ArchUnit 아키텍처 및 E2E 테스트, `coverage-conventions` 적용 모듈 JaCoCo 80% 커버리지 게이트(Fail-Closed), 전 모듈 Spotless·Checkstyle·Error Prone·NullAway·JDK 25 `javadoc` 파싱.
- **주요 명령**:

```bash
./gradlew check :domain:pitest javadoc   # 전체 검증 (CI 게이트 + Javadoc 파싱)
./gradlew spotlessApply                  # palantir-java-format 자동 적용 (ADR-0003)
./gradlew spotlessCheck checkstyleMain   # 포맷·스타일 빠른 검사
./gradlew jooqCodegen                    # 최초 클론 후 IDE 심볼 동기화 (ADR-0002)
./gradlew :boot:bootRun                  # 로컬 실행 (루트 config/application.yml 또는 BOT_* 환경 변수)
```

- **로컬 실행 참고**: `spring-conventions`는 라이브러리 모듈의 `BootRun` 태스크를 비활성화(`enabled = false`)하고, `boot-conventions`가 `:boot:bootRun`만 활성화하며 `workingDir`을 레포 루트로 고정한다(`:boot:test` 작업 디렉터리는 모듈 기본값 유지). `:boot` 클래스패스에 `application.yml`·`logback-spring.xml`이 기본 내장되어 있으므로 별도 `--spring.config.location` 인자 없이 레포 루트 `./config/application.yml`(Git 무시)이나 환경 변수만으로 실행할 수 있다.
- **로컬 실행 환경 변수**: 필수 `BOT_TOKEN`, `BOT_DATASOURCE_URL`, `BOT_DATASOURCE_USERNAME`, `BOT_DATASOURCE_PASSWORD` / 선택 `BOT_OTLP_*`, `BOT_TRACING_SAMPLING_PROBABILITY`, `BOT_LOGGING_*` (`ADR-0006`, `ADR-0007` 참조).

## 작업 흐름

- **구현 순서 (Inside-Out)**: `Domain → Application → Adapter → Configuration → DDL(Flyway)` 순으로 구현하되(단, DB 스키마 추가·변경 시 `:adapter-persistence:compileJava`가 `jooqCodegen`에 의존하므로 `ADR-0002`에 따라 Flyway DDL 작성과 `./gradlew jooqCodegen`을 `:adapter-persistence` 구현보다 먼저 수행한다), 커밋 전 `./gradlew check :domain:pitest javadoc` 통과를 확인한다.
- **ADR 불변 및 Supersede 규약**: 승인되어 기본 브랜치에 머지된 `docs/decisions/NNNN-*.md` 파일은 본문과 `## Status` 헤더를 포함해 일절 수정하지 않는다. 결정을 변경할 때는 새 일련번호 ADR을 작성해 `Supersedes: NNNN`을 명시하고, `docs/decisions/index.md`에서 기존 ADR 행의 상태 열만 `Superseded by NNNN`으로 갱신한다.
- **에이전트 운영 가이드**:
  - **이슈 트래커**: GitHub Issues(`Kairyx-dev/KorConverterBot-SpringBoot`, `gh` CLI) — [docs/agents/issue-tracker.md](docs/agents/issue-tracker.md)
  - **트리아지 라벨**: 5종 표준 라벨(`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`) — [docs/agents/triage-labels.md](docs/agents/triage-labels.md)
  - **도메인 문서·ADR**: 단일 Bounded Context(`GLOSSARY.md` 지연 생성, ADR은 `docs/decisions/`) — [docs/agents/domain.md](docs/agents/domain.md)

## 코드 탐색

- 심볼 정의·호출 경로·동적 디스패치·영향 반경 파악에는 파일 읽기나 텍스트 검색보다 **CodeGraph**(`codegraph_explore` MCP 도구 또는 `codegraph explore "<질의>"`)를 우선 사용한다.
- 텍스트 검색(`grep`)은 리터럴 문자열, SQL 마이그레이션, 설정 키(`application*.yml`, `build.gradle.kts`, `AutoConfiguration.imports`) 조회에만 사용한다.
- 계층별 설계 계약은 대상 패키지의 `package-info.java`와 핵심 타입 상단 `///` 마크다운 Javadoc에서, 아키텍처 결정 배경은 [docs/decisions/index.md](docs/decisions/index.md)에서 확인한다.
