package org.specter.converter.adapter.bot.listener;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Properties;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.requests.restaction.interactions.ReplyCallbackAction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.specter.converter.application.dto.command.AddIgnoreUserCommand;
import org.specter.converter.application.dto.command.RemoveIgnoreUserCommand;
import org.specter.converter.application.dto.result.IgnoreUserResult;
import org.specter.converter.application.port.input.AddIgnoreUserUseCase;
import org.specter.converter.application.port.input.RemoveIgnoreUserUseCase;
import org.springframework.boot.info.BuildProperties;

/// [CommandListener] 슬래시 명령 이벤트 진입점의 명령 분기, UseCase 위임 및 Discord 응답을 검증하는 단위 테스트.
@ExtendWith(MockitoExtension.class)
class CommandListenerTest {

    private static final long USER_ID = 1001L;
    private static final long CHANNEL_ID = 2002L;

    @Mock
    private AddIgnoreUserUseCase addIgnoreUserUseCase;

    @Mock
    private RemoveIgnoreUserUseCase removeIgnoreUserUseCase;

    @Mock
    private SlashCommandInteractionEvent event;

    @Mock
    private ReplyCallbackAction replyAction;

    private BuildProperties buildProperties;
    private CommandListener sut;

    @BeforeEach
    void setUp() {
        Properties properties = new Properties();
        properties.setProperty("version", "2.2.1");
        buildProperties = new BuildProperties(properties);
        sut = new CommandListener(addIgnoreUserUseCase, removeIgnoreUserUseCase, buildProperties);
    }

    @Test
    @DisplayName("/version 명령은 BuildProperties 의 현재 버전 문자열로 응답한다")
    void repliesWithCurrentVersionForVersionCommand() {
        // given
        given(event.getName()).willReturn("version");
        given(event.reply(anyString())).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(event).reply("현재 bot의 버전은 v2.2.1 입니다.");
        verify(replyAction).queue();
        verifyNoInteractions(addIgnoreUserUseCase, removeIgnoreUserUseCase);
    }

    @Test
    @DisplayName("/eco 명령에 content 옵션이 있으면 해당 문자열을 그대로 응답한다")
    void repliesWithProvidedContentForEcoCommand() {
        // given
        given(event.getName()).willReturn("eco");
        given(event.getOption(eq("content"), any())).willReturn("테스트 대사");
        given(event.reply(anyString())).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(event).reply("테스트 대사");
        verify(replyAction).queue();
        verifyNoInteractions(addIgnoreUserUseCase, removeIgnoreUserUseCase);
    }

    @Test
    @DisplayName("/eco 명령에 content 옵션이 없으면 메시지 필요 안내를 응답한다")
    void repliesWithPromptMessageWhenEcoCommandHasNoContentOption() {
        // given
        given(event.getName()).willReturn("eco");
        given(event.getOption(eq("content"), any())).willReturn(null);
        given(event.reply(anyString())).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(event).reply("이 명령어는 메시지가 필요합니다.");
        verify(replyAction).queue();
        verifyNoInteractions(addIgnoreUserUseCase, removeIgnoreUserUseCase);
    }

    @Test
    @DisplayName("알 수 없는 슬래시 명령은 안내 메시지로 응답하고 UseCase 를 호출하지 않는다")
    void repliesWithUnknownMessageForUnregisteredCommand() {
        // given
        given(event.getName()).willReturn("nonexistent");
        given(event.reply(anyString())).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(event).reply("알수없는 명령어 입니다.");
        verify(replyAction).queue();
        verifyNoInteractions(addIgnoreUserUseCase, removeIgnoreUserUseCase);
    }

    @Test
    @DisplayName("/ignore 명령 성공 시 서버 멤버 닉네임으로 UseCase 를 호출하고 무시 등록 응답을 보낸다")
    void addsIgnoreUserWithMemberNicknameAndReplies() {
        // given
        User user = mock(User.class);
        Member member = mock(Member.class);
        given(event.getName()).willReturn("ignore");
        given(event.getUser()).willReturn(user);
        given(user.getIdLong()).willReturn(USER_ID);
        given(event.getChannelIdLong()).willReturn(CHANNEL_ID);
        given(event.getMember()).willReturn(member);
        given(member.getEffectiveName()).willReturn("서버닉네임");
        given(addIgnoreUserUseCase.execute(new AddIgnoreUserCommand(USER_ID, CHANNEL_ID, "서버닉네임")))
                .willReturn(new IgnoreUserResult(1L, USER_ID, CHANNEL_ID, "서버닉네임"));
        given(event.reply(anyString())).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(addIgnoreUserUseCase).execute(new AddIgnoreUserCommand(USER_ID, CHANNEL_ID, "서버닉네임"));
        verify(event).reply("서버닉네임님의 메시지가 무시됩니다.");
        verify(replyAction, never()).setEphemeral(true);
        verify(replyAction).queue();
        verifyNoInteractions(removeIgnoreUserUseCase);
    }

    @Test
    @DisplayName("/ignore 명령에서 멤버 정보가 없으면 사용자 이름으로 폴백해 UseCase 를 호출한다")
    void fallsBackToUserEffectiveNameWhenMemberIsAbsentOnIgnore() {
        // given
        User user = mock(User.class);
        given(event.getName()).willReturn("ignore");
        given(event.getUser()).willReturn(user);
        given(user.getIdLong()).willReturn(USER_ID);
        given(user.getEffectiveName()).willReturn("유저이름");
        given(event.getChannelIdLong()).willReturn(CHANNEL_ID);
        given(event.getMember()).willReturn(null);
        given(addIgnoreUserUseCase.execute(new AddIgnoreUserCommand(USER_ID, CHANNEL_ID, "유저이름")))
                .willReturn(new IgnoreUserResult(1L, USER_ID, CHANNEL_ID, "유저이름"));
        given(event.reply(anyString())).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(addIgnoreUserUseCase).execute(new AddIgnoreUserCommand(USER_ID, CHANNEL_ID, "유저이름"));
        verify(event).reply("유저이름님의 메시지가 무시됩니다.");
        verify(replyAction).queue();
    }

    @Test
    @DisplayName("/ignore 명령에서 UseCase 가 예외를 던지면 이미 등록 안내를 임시(ephemeral) 응답으로 보낸다")
    void repliesEphemeralErrorWhenAddIgnoreUserThrows() {
        // given
        User user = mock(User.class);
        Member member = mock(Member.class);
        given(event.getName()).willReturn("ignore");
        given(event.getUser()).willReturn(user);
        given(user.getIdLong()).willReturn(USER_ID);
        given(event.getChannelIdLong()).willReturn(CHANNEL_ID);
        given(event.getMember()).willReturn(member);
        given(member.getEffectiveName()).willReturn("서버닉네임");
        given(addIgnoreUserUseCase.execute(new AddIgnoreUserCommand(USER_ID, CHANNEL_ID, "서버닉네임")))
                .willThrow(new IllegalStateException("already ignored"));
        given(event.reply(anyString())).willReturn(replyAction);
        given(replyAction.setEphemeral(true)).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(addIgnoreUserUseCase).execute(new AddIgnoreUserCommand(USER_ID, CHANNEL_ID, "서버닉네임"));
        verify(event).reply("이미 무시 목록에 등록되어 있습니다.");
        verify(replyAction).setEphemeral(true);
        verify(replyAction).queue();
    }

    @Test
    @DisplayName("/unignore 명령 성공 시 UseCase 를 호출하고 서버 멤버 닉네임으로 취소 응답을 보낸다")
    void removesIgnoreUserWithMemberNicknameAndReplies() {
        // given
        User user = mock(User.class);
        Member member = mock(Member.class);
        given(event.getName()).willReturn("unignore");
        given(event.getUser()).willReturn(user);
        given(user.getIdLong()).willReturn(USER_ID);
        given(event.getChannelIdLong()).willReturn(CHANNEL_ID);
        given(event.getMember()).willReturn(member);
        given(member.getEffectiveName()).willReturn("서버닉네임");
        given(event.reply(anyString())).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(removeIgnoreUserUseCase).execute(new RemoveIgnoreUserCommand(USER_ID, CHANNEL_ID));
        verify(event).reply("서버닉네임님의 메시지 무시가 취소되었습니다.");
        verify(replyAction, never()).setEphemeral(true);
        verify(replyAction).queue();
        verifyNoInteractions(addIgnoreUserUseCase);
    }

    @Test
    @DisplayName("/unignore 명령에서 멤버 정보가 없으면 사용자 이름으로 폴백해 취소 응답을 보낸다")
    void fallsBackToUserEffectiveNameWhenMemberIsAbsentOnUnignore() {
        // given
        User user = mock(User.class);
        given(event.getName()).willReturn("unignore");
        given(event.getUser()).willReturn(user);
        given(user.getIdLong()).willReturn(USER_ID);
        given(user.getEffectiveName()).willReturn("유저이름");
        given(event.getChannelIdLong()).willReturn(CHANNEL_ID);
        given(event.getMember()).willReturn(null);
        given(event.reply(anyString())).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(removeIgnoreUserUseCase).execute(new RemoveIgnoreUserCommand(USER_ID, CHANNEL_ID));
        verify(event).reply("유저이름님의 메시지 무시가 취소되었습니다.");
        verify(replyAction).queue();
    }

    @Test
    @DisplayName("/unignore 명령에서 UseCase 가 예외를 던지면 미등록 안내를 임시(ephemeral) 응답으로 보낸다")
    void repliesEphemeralErrorWhenRemoveIgnoreUserThrows() {
        // given
        User user = mock(User.class);
        given(event.getName()).willReturn("unignore");
        given(event.getUser()).willReturn(user);
        given(user.getIdLong()).willReturn(USER_ID);
        given(event.getChannelIdLong()).willReturn(CHANNEL_ID);
        willThrow(new IllegalStateException("not found"))
                .given(removeIgnoreUserUseCase)
                .execute(new RemoveIgnoreUserCommand(USER_ID, CHANNEL_ID));
        given(event.reply(anyString())).willReturn(replyAction);
        given(replyAction.setEphemeral(true)).willReturn(replyAction);

        // when
        sut.onSlashCommandInteraction(event);

        // then
        verify(removeIgnoreUserUseCase).execute(new RemoveIgnoreUserCommand(USER_ID, CHANNEL_ID));
        verify(event).reply("무시 목록에 등록되어 있지 않습니다.");
        verify(replyAction).setEphemeral(true);
        verify(replyAction).queue();
    }

    @Test
    @DisplayName("생성자는 필수 의존성이 null 이면 NullPointerException 을 발생시킨다")
    void rejectsNullDependenciesInConstructor() {
        assertThatThrownBy(() -> new CommandListener(null, removeIgnoreUserUseCase, buildProperties))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CommandListener(addIgnoreUserUseCase, null, buildProperties))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CommandListener(addIgnoreUserUseCase, removeIgnoreUserUseCase, null))
                .isInstanceOf(NullPointerException.class);
    }
}
