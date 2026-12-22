/// 순수 도메인 모델(Aggregate Root·값 객체) 패키지.
///
/// ## 설계 경계 및 불변 규약
/// - **외부 의존 금지**: Spring, Jakarta, jOOQ, Jackson, SLF4J/Log4j, Lombok 등
///   외부 프레임워크·런타임 라이브러리에 의존하지 않는 순수 Java로 유지한다
///   (`ADR-0005`에 따라 컴파일 전용 `org.jspecify`만 예외 허용).
/// - **시스템 시계 금지**: 도메인 내부에서 [java.time.Clock]이나 `Instant.now()`를 직접 호출하지 않으며,
///   모든 기준 시각([java.time.Instant])은 Application 계층에서 주입받아 매개변수로 전달받는다.
/// - **풍부한 도메인 모델(Rich Domain Model)**: 비즈니스 규칙·상태 전이·불변식 검증은 Aggregate Root와
///   값 객체 내부에 응집시키며, 빈약한 데이터 홀더(Anemic Model)와 도메인 내 Repository 인터페이스 선언을 금지한다.
/// - **일관성 경계와 참조**: **1 TX = 1 Aggregate** 원칙을 따르며, 다른 Aggregate를 참조할 때는
///   객체 직접 참조 대신 식별자 값 객체(VO)로만 연결한다.
/// - **수명주기 분리**: Aggregate Root는 `private` 생성자 뒤에 신규 생성용 `create()`(도메인 이벤트 등록,
///   미저장 센티널 초기화)와 영속 복원용 `reconstitute()`(이벤트 미등록) 정적 팩토리를 분리한다.
/// - **식별자 값 객체 자체 검증**: 도메인 식별자는 원시 타입 대신 전용 값 객체([IgnoreUserId], [UserId], [ChannelId])로
///   감싸며 `record` 콤팩트 생성자에서 범위 불변식을 즉시 실패(Fail-Fast)로 검증한다.
///   반면 [KrDataIndex]는 음절 조합 알고리즘의 내부 인덱스 전달용 `record`로 별도 콤팩트 생성자 범위 검증을 두지 않는다.
/// - **입력 가드**: [IgnoreUser]의 생성자·팩토리·행위 메서드는 참조 매개변수에 `Objects.requireNonNull`을 적용한다
///   (공백 이름 차단은 인바운드 경계 `AddIgnoreUserCommand`에서, 영속 ID·`version` 무결성은 DB·영속 제약에서 보장).
///
/// ## 명명 규약
/// - Aggregate Root와 값 객체는 도메인 개념을 그대로 반영한 명사(예: `IgnoreUser`, `UserId`, `ChannelId`)를 사용한다.
/// - 책임을 모호하게 만드는 금지 접미사(`*Handler`, `*Processor`, `*Manager`, `*Helper`, `*Util`, `*VO`, `*Entity`)를 사용하지 않는다.
@NullMarked
package org.specter.converter.domain.model;

import org.jspecify.annotations.NullMarked;
