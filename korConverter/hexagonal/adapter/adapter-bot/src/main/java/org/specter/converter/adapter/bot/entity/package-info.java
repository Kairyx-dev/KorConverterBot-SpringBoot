/// Discord 봇 인바운드 어댑터 내부 전용 명령 메타데이터 및 예외 모델 패키지.
///
/// ## 설계 경계 및 격리 계약
/// - **Discord 어댑터 내부 격리**: 슬래시 명령 정의([BotCommand])와 메시지 Embed 편집 불가
///   예외([UnEditableMessageException])는 Discord JDA 프로토콜에 종속된 어댑터 내부 모델이며,
///   `:application`이나 `:domain` 계층으로 노출하거나 역참조하지 않는다.
/// - **패키지명 유지**: `entity` 패키지명은 역사적 명명으로, 도메인 엔티티가 아닌
///   어댑터 내부 보조 타입을 수용한다(신규 도메인·어댑터 타입에는 금지 접미사 `*Entity`를 사용하지 않는다).
@NullMarked
package org.specter.converter.adapter.bot.entity;

import org.jspecify.annotations.NullMarked;
