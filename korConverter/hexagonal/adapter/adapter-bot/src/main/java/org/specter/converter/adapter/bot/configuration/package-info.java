/// Discord 봇 인바운드 어댑터의 Spring Boot 자동 설정 패키지.
///
/// ## 조립 계약
/// - **AutoConfiguration 전용 등록**: `@ComponentScan` 대신 `@AutoConfiguration`과
///   `META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`를 통해
///   JDA 클라이언트와 리스너 빈을 명시적으로 등록한다.
/// - **경계 유지**: 조립 대상은 이 어댑터 내부 컴포넌트와 `:application` Input Port 빈으로 한정하며,
///   `:domain`·`:adapter-persistence`에 직접 의존하지 않는다.
///
/// ## 명명 규약
/// - 모듈별 자동 설정 클래스는 `{Adapter}AutoConfiguration`으로 명명한다(예: [BotAutoConfiguration]).
@NullMarked
package org.specter.converter.adapter.bot.configuration;

import org.jspecify.annotations.NullMarked;
