package org.specter.converter.application.port.output;

import org.specter.converter.application.dto.command.RecordMessageLogCommand;

/// 메시지 변환 처리 이력을 추가 전용(append-only) 감사 로그 저장소에 기록하는 단방향 Output Port.
///
/// ## 설계 경계 및 트랜잭션 참여 계약
/// - **Aggregate 3분할 포트와의 구분**: 메시지 감사 로그는 생명주기나 불변식을 관리하는 Aggregate가 아니므로
///   `Load`·`Save`·`Query` 3분할 포트 대신 단방향 기록 전용 포트(`Record*Port`)로 분리한다.
/// - **트랜잭션 참여**: 구현 어댑터(`MessageLogRecordAdapter`)는 독립 트랜잭션을 시작하지 않고
///   호출자 UseCase([org.specter.converter.application.port.input.ConvertMessageUseCase])의
///   `TransactionTemplate` 물리 트랜잭션에 참여한다.
public interface RecordMessageLogPort {
    /// 메시지 변환 감사 로그 레코드를 저장소에 추가 기록한다.
    ///
    /// @param command 감사 로그에 기록할 메시지 원문·변환 결과·Discord 식별 정보 명령 DTO
    void record(RecordMessageLogCommand command);
}
