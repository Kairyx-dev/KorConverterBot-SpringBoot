package org.specter.converter.adapter.bot.entity;

/// 직전 Discord 메시지를 기존 Embed에 이어 붙여 편집할 수 없을 때 사용하는 어댑터 내부 체크 예외.
///
/// Discord 채널 이력 조회·Embed 병합 정책에 종속된 `adapter-bot` 내부 흐름 제어 예외이며,
/// `MessageListener`가 이를 포착해 신규 Embed 메시지를 전송하는 폴백 경로로 전환한다.
/// `:application`과 `:domain` 계층으로 전파되지 않는다.
public class UnEditableMessageException extends Exception {

    /// 편집 불가 사유 메시지를 담아 예외를 생성한다.
    ///
    /// @param message 편집 불가 사유 설명
    public UnEditableMessageException(String message) {
        super(message);
    }

    /// 직전 Embed의 작성자 표시 이름이 현재 메시지 작성자와 다를 때의 예외를 생성한다.
    ///
    /// @return 작성자 불일치 사유의 [UnEditableMessageException]
    public static UnEditableMessageException diffName() {
        return new UnEditableMessageException("Not Equal Author");
    }

    /// 직전 메시지에 수정 가능한 Discord Embed가 없을 때의 예외를 생성한다.
    ///
    /// @return Embed 부재 사유의 [UnEditableMessageException]
    public static UnEditableMessageException notEmbed() {
        return new UnEditableMessageException("Not Embed Message");
    }

    /// 직전 메시지가 현재 봇 자신이 보낸 메시지가 아닐 때의 예외를 생성한다.
    ///
    /// @return 타 작성자 메시지 사유의 [UnEditableMessageException]
    public static UnEditableMessageException notMyBot() {
        return new UnEditableMessageException("This is not my message");
    }

    /// 채널에 현재 메시지를 제외하고 편집할 직전 메시지가 없을 때의 예외를 생성한다.
    ///
    /// @return 직전 메시지 부재 사유의 [UnEditableMessageException]
    public static UnEditableMessageException noPastMessage() {
        return new UnEditableMessageException("No Past Message");
    }
}
