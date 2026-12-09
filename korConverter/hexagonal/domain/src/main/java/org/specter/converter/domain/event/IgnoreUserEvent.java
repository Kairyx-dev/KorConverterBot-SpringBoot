package org.specter.converter.domain.event;

import java.time.Instant;
import java.util.UUID;

/// [org.specter.converter.domain.model.IgnoreUser] Aggregate가 발행하는 봉인 도메인 이벤트 계층.
///
/// ## 필수 5필드 및 `ADR-0001` 계약
/// - 모든 하위 이벤트는 [#eventId], [#eventType], [#aggregateId], [#occurredAt], [#aggregateVersion] 5개 필드를 반드시 제공한다.
/// - [#aggregateId]는 `ADR-0001`의 DB `BIGSERIAL` 전략에 맞춰 `UUID`가 아닌 `long` 타입을 사용한다.
/// - 새로운 이벤트 종류를 추가할 때는 `permits` 목록에 불변 `record`를 추가하며, 기존 필드 타입 변경 대신 신규 이벤트 타입을 정의한다.
public sealed interface IgnoreUserEvent permits IgnoreUserAddedEvent, IgnoreUserRemovedEvent {
    /// 이벤트 인스턴스의 전역 고유 식별자.
    ///
    /// @return 이벤트 고유 UUID
    UUID eventId();

    /// 이벤트 종류를 식별하는 안정적 타입명(예: `"IGNORE_USER_ADDED"`, `"IGNORE_USER_REMOVED"`).
    ///
    /// @return 이벤트 타입 문자열
    String eventType();

    /// 이벤트를 발생시킨 Aggregate의 `long` 식별자(`ADR-0001`, 미저장 생성 시 `0L`).
    ///
    /// @return `IgnoreUser` Aggregate의 `long` 식별자
    long aggregateId();

    /// Application 계층에서 주입한 이벤트 발생 시각(UTC).
    ///
    /// @return 이벤트 발생 시각
    Instant occurredAt();

    /// 이벤트 발생 시점의 Aggregate 낙관적 락 버전.
    ///
    /// @return Aggregate 버전
    long aggregateVersion();
}
