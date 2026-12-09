package org.specter.converter.application.dto.query;

/// 특정 사용자의 변환 제외 등록 여부를 조회하기 위한 CQRS Level 1 Query DTO.
///
/// 도메인 값 객체(VO) 없이 원시 타입만 담는 불변 `record`로 인바운드 어댑터와 도메인을 격리한다.
/// 별도 콤팩트 생성자 없이 Snowflake 양수 범위 검증을 수행하지 않으며, 원시 `long` 식별자를
/// [org.specter.converter.application.port.output.IgnoreUserQueryPort]로 그대로 전달한다.
///
/// @param userId    Discord 사용자 Snowflake ID
/// @param channelId Discord 채널 Snowflake ID
public record CheckIgnoreUserQuery(long userId, long channelId) {}
