package org.specter.converter.adapter.bot.properties;

import jakarta.validation.constraints.NotBlank;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/// `bot.*` 설정 네임스페이스에서 Discord 봇 인증 정보를 바인딩하는 불변 설정 프로퍼티 레코드.
///
/// `@Validated`와 `@NotBlank`로 기동 시점에 토큰 누락·빈 문자열·공백 문자열을 즉시 차단하며,
/// Discord 설정 세부를 `adapter-bot` 내부에만 격리한다.
///
/// @param token Discord 봇 인증 토큰(`BOT_TOKEN` 환경 변수 등으로 주입)
@ConfigurationProperties(prefix = "bot")
@Validated
public record BotProperties(@NotBlank String token) {}
