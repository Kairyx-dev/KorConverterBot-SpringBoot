package org.specter.converter.adapter.bot.entity;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/// [UnEditableMessageException] 정적 팩토리 메서드와 생성자 계약을 검증하는 단위 테스트.
class UnEditableMessageExceptionTest {

    @Test
    @DisplayName("diffName 팩토리는 작성자 불일치 사유 메시지를 담은 체크 예외를 생성한다")
    void createsDiffNameExceptionWithAuthorMismatchMessage() {
        UnEditableMessageException exception = UnEditableMessageException.diffName();

        assertThat(exception)
                .isInstanceOf(Exception.class)
                .isNotInstanceOf(RuntimeException.class)
                .hasMessage("Not Equal Author");
    }

    @Test
    @DisplayName("notEmbed 팩토리는 Embed 부재 사유 메시지를 담은 체크 예외를 생성한다")
    void createsNotEmbedExceptionWithNotEmbedMessage() {
        UnEditableMessageException exception = UnEditableMessageException.notEmbed();

        assertThat(exception).isInstanceOf(Exception.class).hasMessage("Not Embed Message");
    }

    @Test
    @DisplayName("notMyBot 팩토리는 타 작성자 메시지 사유를 담은 체크 예외를 생성한다")
    void createsNotMyBotExceptionWithNotMyBotMessage() {
        UnEditableMessageException exception = UnEditableMessageException.notMyBot();

        assertThat(exception).isInstanceOf(Exception.class).hasMessage("This is not my message");
    }

    @Test
    @DisplayName("noPastMessage 팩토리는 직전 메시지 부재 사유를 담은 체크 예외를 생성한다")
    void createsNoPastMessageExceptionWithNoPastMessage() {
        UnEditableMessageException exception = UnEditableMessageException.noPastMessage();

        assertThat(exception)
                .isInstanceOf(Exception.class)
                .isNotInstanceOf(RuntimeException.class)
                .hasMessage("No Past Message");
    }

    @Test
    @DisplayName("생성자는 전달받은 사유 메시지를 그대로 보존한다")
    void preservesCustomMessageInConstructor() {
        UnEditableMessageException exception = new UnEditableMessageException("직접 지정한 편집 불가 사유");

        assertThat(exception).hasMessage("직접 지정한 편집 불가 사유");
    }
}
