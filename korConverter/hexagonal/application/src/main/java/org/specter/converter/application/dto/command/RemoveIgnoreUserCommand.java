package org.specter.converter.application.dto.command;

/// 변환 제외 사용자 해제 요청을 전달하는 Command DTO.
///
/// 도메인 값 객체(VO) 없이 원시 타입만 담는 불변 `record`로,
/// 값 객체 변환 및 양수 검증은 Application Service가 도메인 생성 시 수행한다.
///
/// @param userId    Discord 사용자 Snowflake ID
/// @param channelId Discord 채널 Snowflake ID
public record RemoveIgnoreUserCommand(long userId, long channelId) {}
