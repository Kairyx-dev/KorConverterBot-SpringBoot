package org.specter.converter.application.port.output;

import java.util.List;
import org.specter.converter.application.dto.result.IgnoreUserResult;

/// CQRS Level 1 읽기 경로에서 [org.specter.converter.domain.model.IgnoreUser] Aggregate를 거치지 않고
/// 원시 값과 [IgnoreUserResult] DTO로 직접 프로젝션하는 Query Output Port.
///
/// Aggregate 출력 포트 3분할(`Load`·`Save`·`Query`) 중 조회 전담 포트이며,
/// 인바운드 어댑터가 직접 호출하지 않고 반드시 읽기 UseCase를 경유해 사용한다.
public interface IgnoreUserQueryPort {
    /// 지정한 사용자·채널 조합의 변환 제외 등록 존재 여부를 확인한다.
    ///
    /// @param userId    Discord 사용자 Snowflake ID
    /// @param channelId Discord 채널 Snowflake ID
    /// @return 등록되어 있으면 `true`, 그렇지 않으면 `false`
    boolean existsByUserIdAndChannelId(long userId, long channelId);

    /// 지정한 채널에 등록된 모든 변환 제외 사용자 목록을 DTO로 직접 조회한다.
    ///
    /// @param channelId Discord 채널 Snowflake ID
    /// @return 채널 내 변환 제외 사용자 결과 DTO 목록
    List<IgnoreUserResult> findAllByChannelId(long channelId);
}
