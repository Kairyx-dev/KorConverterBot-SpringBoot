/// Discord 봇 어댑터의 외부 설정 프로퍼티 바인딩 패키지.
///
/// ## 설계 계약
/// - `@ConfigurationProperties`와 `@Validated`를 조합해 애플리케이션 기동 시점에 필수 Discord 설정값의
///   유효성을 검증하며, 불변 `record`로 설정을 캡슐화한다.
/// - JSpecify `@NullMarked`는 Adapter·Configuration 계층에서만 허용된다.
///
/// ## 명명 규약
/// - `{Module}Properties` 형태를 사용한다(예: [BotProperties]).
package org.specter.converter.adapter.bot.properties;
