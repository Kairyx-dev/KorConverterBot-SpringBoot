package org.specter.converter.application.dto.command;

/// 메시지 변환 처리 이력을 단방향 감사 로그 포트([org.specter.converter.application.port.output.RecordMessageLogPort])로
/// 전달하는 Command DTO.
///
/// 도메인 VO 없이 영속 어댑터가 그대로 감사 로그 테이블에 추가 기록할 원시·JDK 타입 필드만 담는다.
///
/// @param guildId          Discord 서버(길드) Snowflake ID
/// @param channel          문자열 표현 채널 식별자
/// @param nickName         서버 닉네임(미설정 시 사용자 유효 이름)
/// @param effectiveName    Discord 사용자 유효 이름
/// @param message          원문 메시지
/// @param converted        영타→한글 변환이 실제로 수행되었는지 여부
/// @param convertedMessage 변환된 한글 메시지(미변환 시 빈 문자열)
/// @param channelId        Discord 채널 Snowflake ID
public record RecordMessageLogCommand(
        long guildId,
        String channel,
        String nickName,
        String effectiveName,
        String message,
        boolean converted,
        String convertedMessage,
        long channelId) {}
