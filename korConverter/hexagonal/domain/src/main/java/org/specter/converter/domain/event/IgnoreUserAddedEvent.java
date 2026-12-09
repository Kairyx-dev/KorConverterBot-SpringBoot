package org.specter.converter.domain.event;

import java.time.Instant;
import java.util.UUID;

/// 변환 제외 사용자 Aggregate가 신규 생성되었음을 알리는 도메인 이벤트.
///
/// [org.specter.converter.domain.model.IgnoreUser#create] 시점에 등록되며,
/// DB `BIGSERIAL` 발급 이전이므로 `aggregateId`는 `0L`([org.specter.converter.domain.model.IgnoreUserId#UNSAVED])을 가진다.
///
/// @param eventId          이벤트 고유 식별자
/// @param eventType        이벤트 타입명(`"IGNORE_USER_ADDED"`)
/// @param aggregateId      `long` Aggregate 식별자(생성 시점 미저장 센티널 `0L`)
/// @param occurredAt       이벤트 발생 시각(UTC)
/// @param aggregateVersion 생성 시점 Aggregate 버전(`0L`)
public record IgnoreUserAddedEvent(
        UUID eventId, String eventType, long aggregateId, Instant occurredAt, long aggregateVersion)
        implements IgnoreUserEvent {}
