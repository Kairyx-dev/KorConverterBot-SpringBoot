package org.specter.converter.application.service;

import java.time.Clock;
import java.util.Objects;
import org.specter.converter.application.dto.command.AddIgnoreUserCommand;
import org.specter.converter.application.dto.result.IgnoreUserResult;
import org.specter.converter.application.port.input.AddIgnoreUserUseCase;
import org.specter.converter.application.port.output.LoadIgnoreUserPort;
import org.specter.converter.application.port.output.SaveIgnoreUserPort;
import org.specter.converter.domain.exception.IgnoreUserAlreadyExistsException;
import org.specter.converter.domain.model.ChannelId;
import org.specter.converter.domain.model.IgnoreUser;
import org.specter.converter.domain.model.UserId;

/// [AddIgnoreUserUseCase]를 구현하는 변환 제외 사용자 등록 Application Service.
///
/// ## 4역할 오케스트레이션
/// 1. **입력 변환**: [AddIgnoreUserCommand]의 원시 식별자를 [UserId], [ChannelId] 값 객체로 변환한다.
/// 2. **로드**: [LoadIgnoreUserPort]로 기존 등록 여부를 확인하고 중복이면 [IgnoreUserAlreadyExistsException]을 던진다.
/// 3. **도메인 위임**: 주입받은 [Clock]의 현재 UTC 시각을 전달해 [IgnoreUser#create]로 Aggregate를 생성한다.
/// 4. **저장**: [SaveIgnoreUserPort#save]에 영속화와 동일 트랜잭션 도메인 이벤트 발행을 위임한다.
///
/// Spring 어노테이션(`@Service`, `@Transactional`)을 두지 않으며,
/// 쓰기 트랜잭션과 `Observation` 경계는 `configuration` 모듈의 동적 프록시가 부여한다.
public class AddIgnoreUserService implements AddIgnoreUserUseCase {

    private final LoadIgnoreUserPort loadPort;
    private final SaveIgnoreUserPort savePort;
    private final Clock clock;

    /// 필요한 출력 포트와 시계를 주입받아 서비스를 생성한다.
    ///
    /// @param loadPort 기존 Aggregate 중복 확인용 로드 포트
    /// @param savePort 신규 Aggregate 저장 및 이벤트 발행 포트
    /// @param clock    생성 시각(UTC) 주입용 시계
    public AddIgnoreUserService(LoadIgnoreUserPort loadPort, SaveIgnoreUserPort savePort, Clock clock) {
        this.loadPort = Objects.requireNonNull(loadPort, "loadPort");
        this.savePort = Objects.requireNonNull(savePort, "savePort");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public IgnoreUserResult execute(AddIgnoreUserCommand command) {
        Objects.requireNonNull(command, "command");

        var userId = new UserId(command.userId());
        var channelId = new ChannelId(command.channelId());

        loadPort.loadByUserIdAndChannelId(userId, channelId).ifPresent(existing -> {
            throw new IgnoreUserAlreadyExistsException(userId.value(), channelId.value());
        });

        var ignoreUser = IgnoreUser.create(userId, channelId, command.name(), clock.instant());
        savePort.save(ignoreUser);

        return new IgnoreUserResult(ignoreUser.id().value(), command.userId(), command.channelId(), command.name());
    }
}
