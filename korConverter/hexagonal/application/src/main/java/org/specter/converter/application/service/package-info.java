/// UseCase 인터페이스를 구현하는 Application Service 오케스트레이션 패키지.
///
/// ## 4역할 오케스트레이션 계약
/// - Command Application Service는 비즈니스 분기를 직접 구현하지 않고 다음 4가지 역할만 수행한다.
///   1. **입력 변환**: Command DTO의 원시 값을 도메인 값 객체(VO)로 변환한다.
///   2. **로드**: `Load*Port`를 통해 대상 Aggregate를 조회하거나 중복·존재 여부를 확인한다.
///   3. **도메인 위임**: Aggregate 팩토리·행위 메서드 또는 순수 Domain Service에 규칙 실행을 위임한다
///      (시각은 주입받은 [java.time.Clock]에서 `Instant`로 변환해 전달).
///   4. **저장**: `Save*Port`에 영속화·삭제를 위임한다.
/// - Query Application Service는 CQRS Level 1 원칙에 따라 Aggregate를 거치지 않고 `*QueryPort`에 직접 위임한다.
///
/// ## 금지 규약
/// - **프레임워크 어노테이션 금지**: `@Service`, `@Component`, `@Transactional`, Lombok 등을 사용하지 않는다
///   (`ADR-0005`에 따라 컴파일 전용 `org.jspecify`만 예외 허용).
///   빈 조립과 트랜잭션(`TransactionTemplate`)·관측(`Observation`) 경계는 `configuration` 모듈의 동적 프록시가 부여한다.
/// - **이벤트 직접 발행 금지**: Application Service는 `ApplicationEventPublisher`를 주입받지 않으며,
///   도메인 이벤트 수거 및 동기 발행은 `Save*Port` 어댑터가 동일 물리 트랜잭션 내에서 담당한다.
/// - **UseCase 간 직접 호출 금지**: 다른 `*UseCase`를 주입받아 연쇄 호출하지 않으며 **1 TX = 1 Aggregate**를 지킨다.
///
/// ## 명명 규약
/// - `{Verb}{Subject}Service` (예: [AddIgnoreUserService], [RemoveIgnoreUserService], [CheckIgnoreUserService])
@NullMarked
package org.specter.converter.application.service;

import org.jspecify.annotations.NullMarked;
