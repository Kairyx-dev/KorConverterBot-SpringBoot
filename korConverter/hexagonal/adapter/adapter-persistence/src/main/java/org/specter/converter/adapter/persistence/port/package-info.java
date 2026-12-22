/// jOOQ 기반 아웃바운드 영속·조회·감사 기록 어댑터 패키지.
///
/// ## 영속 및 CQRS 설계 계약
/// - **jOOQ 전용 / JPA 금지 및 DSL 위임 전담**: 모든 DB 접근은 jOOQ [org.jooq.DSLContext]와 Flyway 마이그레이션
///   (`db/migration/*.sql`)으로 관리하며, JPA(`jakarta.persistence.*`) 사용과 어댑터 내부 비즈니스 로직 배치를 금지한다.
/// - **어댑터 격리**: `:application` Output Port와 `:domain` 모델에만 의존하며 `adapter-bot`과 상호 참조하지 않는다.
/// - **Aggregate 복원 매핑**: `Load*Port` 구현체는 조회 레코드에서 반드시 `reconstitute()`로 Aggregate를 복원하며
///   `create()`를 호출하지 않는다. 단순 Aggregate는 어댑터 내부에서 직접 매핑하고, 변환 로직이 복잡해지면
///   전용 매퍼 클래스로 분리한다.
/// - **낙관적 락**: 영속 Aggregate의 변경·삭제는 `WHERE version = ?` 조건을 강제하며,
///   영향 행 수가 `0`이면 [OptimisticLockException]을 발생시킨다.
/// - **동일 트랜잭션 동기 이벤트 발행**: `Save*Port` 어댑터는 저장·삭제 시 Aggregate의 `pullDomainEvents()`를
///   수거해 별도 Outbox 테이블 없이 [org.springframework.context.ApplicationEventPublisher]로
///   **호출자의 동일 물리 트랜잭션 내**에서 동기 발행한다.
/// - **어댑터 내부 트랜잭션 시작 금지**: 어댑터는 자체 트랜잭션을 열지 않고 `configuration` 모듈의
///   UseCase `TransactionTemplate` 프록시가 시작한 물리 트랜잭션에 참여한다.
/// - **CQRS Level 1 조회 프로젝션**: `*QueryAdapter`는 Aggregate를 복원하지 않고 jOOQ 결과를 원시 값·Result DTO로
///   직접 프로젝션한다.
///
/// ## 명명 규약
/// - Aggregate 영속 어댑터: `{Subject}PersistenceAdapter` (예: [IgnoreUserPersistenceAdapter])
/// - CQRS 조회 어댑터: `{Subject}QueryAdapter` (예: [IgnoreUserQueryAdapter])
/// - 단방향 감사 기록 어댑터: `{Subject}RecordAdapter` (예: [MessageLogRecordAdapter])
@NullMarked
package org.specter.converter.adapter.persistence.port;

import org.jspecify.annotations.NullMarked;
