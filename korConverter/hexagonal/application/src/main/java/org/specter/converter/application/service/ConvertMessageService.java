package org.specter.converter.application.service;

import java.util.Objects;
import org.specter.converter.application.dto.command.ConvertMessageCommand;
import org.specter.converter.application.dto.command.RecordMessageLogCommand;
import org.specter.converter.application.dto.result.ConvertMessageResult;
import org.specter.converter.application.port.input.ConvertMessageUseCase;
import org.specter.converter.application.port.output.RecordMessageLogPort;
import org.specter.converter.domain.service.ConversionDomainService;

/// [ConvertMessageUseCase]를 구현하는 영타→한글 메시지 변환 및 감사 로그 기록 Application Service.
///
/// ## 오케스트레이션 계약
/// - 비즈니스 변환 규칙을 직접 구현하지 않고 순수 도메인 서비스([ConversionDomainService])에
///   변환 가능 여부 판별과 두벌식 한글 조합을 위임한다.
/// - 변환 여부와 무관하게 [RecordMessageLogPort#record]를 호출해 처리 이력을 기록하며,
///   이 기록은 `configuration` 모듈이 UseCase에 부여한 쓰기 `TransactionTemplate` 물리 트랜잭션에 참여한다.
/// - Spring 어노테이션(`@Service`, `@Transactional`)을 두지 않으며, 다른 UseCase를 직접 호출하지 않는다.
public class ConvertMessageService implements ConvertMessageUseCase {

    private final ConversionDomainService conversionDomainService;
    private final RecordMessageLogPort recordMessageLogPort;

    /// 변환 도메인 서비스와 감사 로그 기록 포트를 주입받아 서비스를 생성한다.
    ///
    /// @param conversionDomainService 무상태 영타→한글 변환 도메인 서비스
    /// @param recordMessageLogPort    단방향 감사 로그 기록 출력 포트
    public ConvertMessageService(
            ConversionDomainService conversionDomainService, RecordMessageLogPort recordMessageLogPort) {
        this.conversionDomainService = Objects.requireNonNull(conversionDomainService, "conversionDomainService");
        this.recordMessageLogPort = Objects.requireNonNull(recordMessageLogPort, "recordMessageLogPort");
    }

    @Override
    public ConvertMessageResult execute(ConvertMessageCommand command) {
        Objects.requireNonNull(command, "command");

        var message = command.message();
        var available = conversionDomainService.checkAvailableStr(message);

        String convertedMessage;
        if (available) {
            convertedMessage = conversionDomainService.engToKor(message);
        } else {
            convertedMessage = "";
        }

        recordMessageLogPort.record(new RecordMessageLogCommand(
                command.guildId(),
                String.valueOf(command.channelId()),
                command.nickName(),
                command.effectiveName(),
                message,
                available,
                convertedMessage,
                command.channelId()));

        return new ConvertMessageResult(message, convertedMessage, available);
    }
}
