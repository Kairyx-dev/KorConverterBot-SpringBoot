package org.specter.converter.application.port.output;

import java.util.Optional;
import org.specter.converter.domain.model.ChannelId;
import org.specter.converter.domain.model.IgnoreUser;
import org.specter.converter.domain.model.UserId;

/// [IgnoreUser] Aggregate를 영속 저장소에서 복원하는 Load Output Port.
///
/// Aggregate 출력 포트 3분할(`Load`·`Save`·`Query`) 중 Command 실행 전 Aggregate 로딩을 전담한다.
/// 구현 어댑터는 저장소 레코드에서 반드시 [IgnoreUser#reconstitute]로 Aggregate를 복원해야 한다.
public interface LoadIgnoreUserPort {
    /// 사용자·채널 식별자 조합으로 [IgnoreUser] Aggregate를 조회해 복원한다.
    ///
    /// @param userId    Discord 사용자 식별자 값 객체
    /// @param channelId Discord 채널 식별자 값 객체
    /// @return 존재하면 복원된 [IgnoreUser], 없으면 [Optional#empty]
    Optional<IgnoreUser> loadByUserIdAndChannelId(UserId userId, ChannelId channelId);
}
