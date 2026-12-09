package org.specter.converter.adapter.persistence.port;

import static org.specter.converter.adapter.persistence.generated.Tables.MESSAGE_LOG;

import java.util.Objects;
import org.jooq.DSLContext;
import org.specter.converter.application.dto.command.RecordMessageLogCommand;
import org.specter.converter.application.port.output.RecordMessageLogPort;

/// [RecordMessageLogPort]를 구현하는 jOOQ 기반 단방향 메시지 변환 감사 로그 기록 어댑터.
///
/// ## 설계 및 트랜잭션 참여 계약
/// - **추가 전용(Append-Only) 감사 기록**: Aggregate 생명주기나 낙관적 락·도메인 이벤트 발행을 수반하지 않고,
///   jOOQ [DSLContext]로 `MESSAGE_LOG` 테이블에 변환 처리 이력 레코드를 직접 `INSERT`한다.
/// - **비즈니스 로직 비배치**: jOOQ DSL 위임만 수행하며 변환 판정 등 비즈니스 규칙을 포함하지 않는다.
/// - **호출자 트랜잭션 참여**: 자체 트랜잭션을 열지 않고 `configuration` 모듈의
///   [org.specter.converter.application.port.input.ConvertMessageUseCase] `TransactionTemplate` 프록시가
///   시작한 물리 트랜잭션에 참여한다.
public class MessageLogRecordAdapter implements RecordMessageLogPort {

    private final DSLContext dsl;

    /// jOOQ 실행 컨텍스트를 주입받아 감사 로그 기록 어댑터를 생성한다.
    ///
    /// @param dsl jOOQ [DSLContext]
    public MessageLogRecordAdapter(DSLContext dsl) {
        this.dsl = Objects.requireNonNull(dsl, "dsl");
    }

    @Override
    public void record(RecordMessageLogCommand command) {
        Objects.requireNonNull(command, "command");
        dsl.insertInto(MESSAGE_LOG)
                .set(MESSAGE_LOG.GUILD, String.valueOf(command.guildId()))
                .set(MESSAGE_LOG.CHANNEL, command.channel())
                .set(MESSAGE_LOG.NICK_NAME, command.nickName())
                .set(MESSAGE_LOG.EFFECTIVE_NAME, command.effectiveName())
                .set(MESSAGE_LOG.MESSAGE, command.message())
                .set(MESSAGE_LOG.IS_CONVERTED, command.converted())
                .set(MESSAGE_LOG.CONVERTED_MESSAGE, command.convertedMessage())
                .set(MESSAGE_LOG.CHANNEL_ID, command.channelId())
                .execute();
    }
}
