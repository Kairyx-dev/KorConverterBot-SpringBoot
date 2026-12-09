package org.specter.converter.application.dto.result;

/// 변환 제외 사용자 등록 및 조회 결과를 반환하는 Result DTO.
///
/// Aggregate나 도메인 값 객체(VO)를 인바운드 어댑터로 누출하지 않기 위해 원시·JDK 타입만 담는다.
///
/// @param id        영속 식별자(`long`, 신규 생성 직후 미저장 센티널 `0L` 또는 조회 시 DB 발급 ID)
/// @param userId    Discord 사용자 Snowflake ID
/// @param channelId Discord 채널 Snowflake ID
/// @param name      표시용 사용자 이름
public record IgnoreUserResult(long id, long userId, long channelId, String name) {}
