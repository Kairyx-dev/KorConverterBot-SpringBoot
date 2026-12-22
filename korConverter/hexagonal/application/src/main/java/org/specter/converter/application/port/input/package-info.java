/// Application 입력 포트(UseCase) 패키지.
///
/// ## 설계 계약
/// - **필수 단일 진입점**: 인바운드 어댑터(`adapter-bot` 등)의 모든 Command와 Query는 반드시 이 패키지의
///   `*UseCase` 인터페이스를 경유해야 하며, CRUD 포트나 `QueryPort`를 직접 우회 호출하는 것을 금지한다.
/// - **트랜잭션 및 관측 경계**: 각 UseCase 메서드는 하나의 트랜잭션 경계(**1 TX = 1 Aggregate**)이자
///   관측(`Observation`) 경계이며, `configuration` 모듈의 동적 프록시가 실행 시점에 바깥쪽 `Observation` →
///   안쪽 `TransactionTemplate` 순서로 감싼다.
/// - **UseCase 간 직접 호출 금지**: 한 UseCase 구현체가 다른 UseCase를 직접 호출하지 않는다.
/// - **프레임워크 비의존**: `:application` 모듈은 런타임에 `:domain`에만 의존하며 Spring·Jakarta·jOOQ·Lombok을
///   사용하지 않는다(`ADR-0005`에 따라 컴파일 전용 `org.jspecify`만 예외 허용).
///
/// ## 명명 규약
/// - `{Verb}{Subject}UseCase` (예: [AddIgnoreUserUseCase], [RemoveIgnoreUserUseCase], [CheckIgnoreUserUseCase])
/// - 진입 메서드는 `execute(...)`로 통일한다.
@NullMarked
package org.specter.converter.application.port.input;

import org.jspecify.annotations.NullMarked;
