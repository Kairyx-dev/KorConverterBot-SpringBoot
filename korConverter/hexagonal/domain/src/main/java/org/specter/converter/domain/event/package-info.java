/// 도메인 이벤트 패키지.
///
/// ## 설계 계약
/// - **Aggregate별 봉인 계층**: 도메인 이벤트는 Aggregate마다 하나의 `sealed interface`로 정의하고,
///   구체 이벤트는 `permits`로 열거된 불변 `record`로 구현해 소비자 측의 완전한 패턴 매칭을 보장한다.
/// - **필수 5필드 및 ID 전략(`ADR-0001`)**: 모든 도메인 이벤트는 `eventId`([java.util.UUID]),
///   `eventType`([String]), `aggregateId`(`long`), `occurredAt`([java.time.Instant]), `aggregateVersion`(`long`)
///   5개 필드를 필수로 갖춘다. `aggregateId`는 `ADR-0001`의 DB `BIGSERIAL` 전략에 따라 `UUID`가 아닌 `long`을 사용한다.
/// - **시각 주입**: `occurredAt`은 도메인 내부에서 시스템 시계를 호출하지 않고 Application 계층이 전달한 [java.time.Instant]를 기록한다.
/// - **외부 의존 금지**: `:domain` 모듈 순수성 원칙에 따라 프레임워크·로깅·Lombok 의존을 금지한다
///   (`ADR-0005`에 따라 컴파일 전용 `org.jspecify`만 예외 허용).
///
/// ## 이벤트 진화 규칙
/// - 필드 추가는 하위 호환을 유지하는 선택적·가산적 확장으로 수행한다.
/// - 기존 필드 제거 전에는 반드시 `@Deprecated`로 유예 기간을 두고 소비자를 먼저 이전한다.
/// - 필드 타입 변경 등 비호환 변경이 필요하면 기존 이벤트를 변형하지 않고 신규 이벤트 타입을 추가해 `permits` 목록에 등록한다.
///
/// ## 명명 규약
/// - 상위 봉인 인터페이스: `{AggregateRoot}Event` (예: [IgnoreUserEvent])
/// - 구체 이벤트 레코드: `{AggregateRoot}{PastTenseVerb}Event` (예: [IgnoreUserAddedEvent], [IgnoreUserRemovedEvent])
@NullMarked
package org.specter.converter.domain.event;

import org.jspecify.annotations.NullMarked;
