/// Application 출력 포트(Output Port) 패키지.
///
/// ## 3분할 Aggregate 포트 및 단방향 감사 포트 계약
/// - **Aggregate 3분할**: 하나의 거대한 저장소 인터페이스(`JpaOutPort` 등) 대신 역할별로 출력 포트를 분리한다.
///   - `Load{Subject}Port`: Command 실행 전 영속 저장소에서 Aggregate Root를 `Optional<Aggregate>`로 복원한다
///     (예: [LoadIgnoreUserPort]).
///   - `Save{Subject}Port`: Aggregate의 저장·삭제를 수행하고 `pullDomainEvents()`로 도메인 이벤트를 수거해
///     동일 물리 트랜잭션 내에서 동기 발행한다(예: [SaveIgnoreUserPort]).
///   - `{Subject}QueryPort`: CQRS Level 1 원칙에 따라 Aggregate를 거치지 않고 조회용 원시 타입·결과 DTO로
///     직접 프로젝션한다(예: [IgnoreUserQueryPort]).
/// - **단방향 감사 기록 포트**: Aggregate 일관성 경계 밖의 추가 전용(append-only) 감사 로그 기록은
///   `Record*Port`(예: [RecordMessageLogPort])로 분리해 호출자 트랜잭션에 참여한다.
/// - **의존 경계**: `:domain` 타입과 `:application` DTO만 노출하며 jOOQ·Spring 등 영속 기술 세부를 누출하지 않는다.
///
/// ## 명명 규약
/// - Aggregate 출력 포트: `Load{Subject}Port`, `Save{Subject}Port`, `{Subject}QueryPort`
/// - 단방향 감사 포트: `Record{Subject}Port`
@NullMarked
package org.specter.converter.application.port.output;

import org.jspecify.annotations.NullMarked;
