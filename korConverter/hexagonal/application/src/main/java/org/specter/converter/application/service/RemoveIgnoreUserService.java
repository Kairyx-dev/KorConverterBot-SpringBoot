package org.specter.converter.application.service;

import java.time.Clock;
import java.util.Objects;
import org.specter.converter.application.dto.command.RemoveIgnoreUserCommand;
import org.specter.converter.application.port.input.RemoveIgnoreUserUseCase;
import org.specter.converter.application.port.output.LoadIgnoreUserPort;
import org.specter.converter.application.port.output.SaveIgnoreUserPort;
import org.specter.converter.domain.exception.IgnoreUserNotFoundException;
import org.specter.converter.domain.model.ChannelId;
import org.specter.converter.domain.model.UserId;

/// [RemoveIgnoreUserUseCase]를 구현하는 변환 제외 사용자 해제 Application Service.
///
/// ## 4역할 오케스트레이션
/// 1. **입력 변환**: [RemoveIgnoreUserCommand]의 원시 식별자를 [UserId], [ChannelId] 값 객체로 변환한다.
/// 2. **로드**: [LoadIgnoreUserPort]로 대상 Aggregate를 복원하고 미존재 시 [IgnoreUserNotFoundException]을 던진다.
/// 3. **도메인 위임**: 주입받은 [Clock]의 현재 UTC 시각으로 `markForRemoval`을 호출해 삭제 이벤트를 등록한다.
/// 4. **저장(삭제)**: [SaveIgnoreUserPort#delete]에 낙관적 락 삭제와 동일 트랜잭션 도메인 이벤트 발행을 위임한다.
///
/// 프레임워크 어노테이션 없이 순수 Java로 유지되며, 트랜잭션·관측 프록시는 `configuration` 모듈이 조립한다.
public class RemoveIgnoreUserService implements RemoveIgnoreUserUseCase {

    private final LoadIgnoreUserPort loadPort;
    private final SaveIgnoreUserPort savePort;
    private final Clock clock;

    /// 필요한 출력 포트와 시계를 주입받아 서비스를 생성한다.
    ///
    /// @param loadPort 삭제 대상 Aggregate 복원용 로드 포트
    /// @param savePort Aggregate 삭제 및 이벤트 발행 포트
    /// @param clock    삭제 시각(UTC) 주입용 시계
    public RemoveIgnoreUserService(LoadIgnoreUserPort loadPort, SaveIgnoreUserPort savePort, Clock clock) {
        this.loadPort = Objects.requireNonNull(loadPort, "loadPort");
        this.savePort = Objects.requireNonNull(savePort, "savePort");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public void execute(RemoveIgnoreUserCommand command) {
        Objects.requireNonNull(command, "command");

        var userId = new UserId(command.userId());
        var channelId = new ChannelId(command.channelId());

        var ignoreUser = loadPort.loadByUserIdAndChannelId(userId, channelId)
                .orElseThrow(() -> new IgnoreUserNotFoundException(userId.value(), channelId.value()));

        ignoreUser.markForRemoval(clock.instant());
        savePort.delete(ignoreUser);
    }
}
