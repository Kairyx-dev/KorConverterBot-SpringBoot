/// Discord JDA 인바운드 이벤트 리스너 패키지.
///
/// ## 의존 경계 및 설계 계약
/// - **Input Port 전용 의존**: 리스너는 `:application`의 `*UseCase` 인터페이스와 원시 타입 `record` DTO만
///   호출하며, `:domain` 모듈(`model`·`event`·`service`·`exception`)과 `:adapter-persistence` 모듈에
///   일절 의존하지 않는다(ArchUnit 및 모듈 의존성으로 강제).
/// - **Discord API 격리**: JDA [net.dv8tion.jda.api.hooks.ListenerAdapter], 슬래시 명령 응답, Embed 메시지
///   편집·전송 등 플랫폼 종속 로직은 이 어댑터 내부에만 격리한다.
/// - **트랜잭션 시작 금지**: 리스너 내부에서 트랜잭션을 직접 열지 않으며, 트랜잭션 경계는 주입받은
///   UseCase 프록시에 위임한다.
/// - **Null 안전성**: `ADR-0005`에 따라 패키지 단위 JSpecify `@NullMarked`와 NullAway 빌드 게이트로 정적 null 안전성을 강제한다.
///
/// ## 명명 규약
/// - JDA 이벤트 유형에 맞춰 `{EventCategory}Listener`로 명명하며(예: [CommandListener], [MessageListener]),
///   금지 접미사(`*Handler`, `*Processor`, `*Manager`, `*Helper`, `*Util`)를 사용하지 않는다.
@NullMarked
package org.specter.converter.adapter.bot.listener;

import org.jspecify.annotations.NullMarked;
