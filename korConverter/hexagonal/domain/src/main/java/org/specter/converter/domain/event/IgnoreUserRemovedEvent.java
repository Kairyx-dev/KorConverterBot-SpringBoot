package org.specter.converter.domain.event;

import java.time.Instant;
import java.util.UUID;

/// 변환 제외 사용자 Aggregate가 삭제 예정 상태로 표시되었음을 알리는 도메인 이벤트.
///
/// [org.specter.converter.domain.model.IgnoreUser#markForRemoval] 호출 시 등록되며,
/// 영속 어댑터의 `delete` 수행 후 동일 물리 트랜잭션 내에서 동기 발행된다.
///
/// @param eventId          이벤트 고유 식별자
/// @param eventType        이벤트 타입명(`"IGNORE_USER_REMOVED"`)
/// @param aggregateId      삭제 대상 `IgnoreUser` Aggregate의 `long` 식별자(`ADR-0001`)
/// @param occurredAt       삭제 발생 시각(UTC)
/// @param aggregateVersion 삭제 시점 Aggregate 낙관적 락 버전
public record IgnoreUserRemovedEvent(
        UUID eventId, String eventType, long aggregateId, Instant occurredAt, long aggregateVersion)
        implements IgnoreUserEvent {}
