package org.specter.converter.application.port.input;

import org.specter.converter.application.dto.command.ConvertMessageCommand;
import org.specter.converter.application.dto.result.ConvertMessageResult;

/// 영타 메시지를 한글로 변환하고 변환 감사 로그를 기록하는 Command Input Port(UseCase).
///
/// `configuration` 모듈에서 바깥쪽 `Observation` → 안쪽 쓰기 `TransactionTemplate` 동적 프록시로 감싸져
/// 영타→한글 변환과 단방향 감사 로그 기록(`RecordMessageLogPort`)이 하나의 트랜잭션 경계에서 실행된다.
public interface ConvertMessageUseCase {
    /// 입력 메시지의 변환 가능 여부를 판별해 영타→한글 변환을 수행하고 감사 로그를 기록한다.
    ///
    /// @param command 변환할 메시지 원문 및 Discord 문맥 메타데이터를 담은 명령 DTO
    /// @return 원문·변환 결과·변환 수행 여부를 담은 결과 DTO
    ConvertMessageResult execute(ConvertMessageCommand command);
}
