package org.specter.converter.adapter.bot.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.awt.Color;
import java.util.List;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.MessageHistory;
import net.dv8tion.jda.api.entities.SelfUser;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.entities.channel.unions.MessageChannelUnion;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.requests.RestAction;
import net.dv8tion.jda.api.requests.restaction.AuditableRestAction;
import net.dv8tion.jda.api.requests.restaction.MessageCreateAction;
import net.dv8tion.jda.api.requests.restaction.MessageEditAction;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import net.dv8tion.jda.api.utils.messages.MessageEditData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.specter.converter.application.dto.command.ConvertMessageCommand;
import org.specter.converter.application.dto.query.CheckIgnoreUserQuery;
import org.specter.converter.application.dto.result.ConvertMessageResult;
import org.specter.converter.application.port.input.CheckIgnoreUserUseCase;
import org.specter.converter.application.port.input.ConvertMessageUseCase;

/// [MessageListener] 메시지 수신 이벤트 진입점의 필터링, 변환, 임베드 수정 및 신규 임베드 폴백을 검증하는 단위 테스트.
@ExtendWith(MockitoExtension.class)
class MessageListenerTest {

    private static final long GUILD_ID = 10L;
    private static final long CHANNEL_ID = 20L;
    private static final long USER_ID = 30L;
    private static final long INCOMING_MESSAGE_ID = 100L;
    private static final long PAST_MESSAGE_ID = 99L;
    private static final String BOT_ID = "999999";
    private static final String OTHER_USER_ID = "888888";
    private static final String AVATAR_URL = "https://cdn.example.com/avatar.png";
    private static final String DEFAULT_AVATAR_URL = "https://cdn.example.com/default-avatar.png";
    private static final Color EMBED_COLOR = new Color(255, 216, 228);

    @Mock
    private ConvertMessageUseCase convertMessageUseCase;

    @Mock
    private CheckIgnoreUserUseCase checkIgnoreUserUseCase;

    @Mock
    private MessageReceivedEvent event;

    @Mock
    private Guild guild;

    @Mock
    private MessageChannelUnion channel;

    @Mock
    private User author;

    @Mock
    private Member member;

    @Mock
    private Message incomingMessage;

    @Mock
    private AuditableRestAction<Void> deleteAction;

    private MessageListener sut;

    @BeforeEach
    void setUp() {
        sut = new MessageListener(convertMessageUseCase, checkIgnoreUserUseCase);
    }

    @Test
    @DisplayName("DM(PRIVATE) 채널 메시지는 무시 조회나 변환을 수행하지 않고 스킵한다")
    void skipsPrivateChannelMessage() {
        stubBaseEvent("테스트길드", "DM", null, "유저이름", "dkssud");
        given(event.isFromType(ChannelType.PRIVATE)).willReturn(true);
        given(incomingMessage.getContentDisplay()).willReturn("dkssud");

        sut.onMessageReceived(event);

        verifyNoInteractions(checkIgnoreUserUseCase, convertMessageUseCase);
        verify(incomingMessage, never()).delete();
        verify(channel, never()).sendMessage(any(MessageCreateData.class));
        verify(channel, never()).getHistory();
    }

    @Test
    @DisplayName("봇이 작성한 메시지는 무시 조회나 변환을 수행하지 않고 스킵한다")
    void skipsBotAuthorMessage() {
        stubBaseEvent("테스트길드", "일반", member, "봇유저", "dkssud");
        given(member.getEffectiveName()).willReturn("봇닉네임");
        given(event.isFromType(ChannelType.PRIVATE)).willReturn(false);
        given(author.isBot()).willReturn(true);

        sut.onMessageReceived(event);

        verifyNoInteractions(checkIgnoreUserUseCase, convertMessageUseCase);
        verify(incomingMessage, never()).delete();
        verify(channel, never()).sendMessage(any(MessageCreateData.class));
    }

    @Test
    @DisplayName("무시 대상 사용자의 메시지는 변환 UseCase 를 호출하지 않고 스킵한다")
    void skipsIgnoredUserMessage() {
        stubConvertableChecks("dkssud", true);

        sut.onMessageReceived(event);

        verify(checkIgnoreUserUseCase).execute(new CheckIgnoreUserQuery(USER_ID, CHANNEL_ID));
        verifyNoInteractions(convertMessageUseCase);
        verify(incomingMessage, never()).delete();
        verify(channel, never()).sendMessage(any(MessageCreateData.class));
    }

    @Test
    @DisplayName("변환이 불필요한 메시지는 삭제하거나 임베드를 전송·수정하지 않는다")
    void doesNotDeleteOrSendWhenConversionIsNotNeeded() {
        stubConvertableChecks("안녕하세요", false);
        given(guild.getIdLong()).willReturn(GUILD_ID);
        given(convertMessageUseCase.execute(new ConvertMessageCommand("안녕하세요", GUILD_ID, CHANNEL_ID, "서버닉네임", "유저이름")))
                .willReturn(new ConvertMessageResult("안녕하세요", "안녕하세요", false));

        sut.onMessageReceived(event);

        verify(convertMessageUseCase)
                .execute(new ConvertMessageCommand("안녕하세요", GUILD_ID, CHANNEL_ID, "서버닉네임", "유저이름"));
        verify(incomingMessage, never()).delete();
        verify(channel, never()).sendMessage(any(MessageCreateData.class));
        verify(channel, never()).getHistory();
    }

    @Test
    @DisplayName("변환 성공 후 직전 메시지가 동일 작성자의 봇 임베드이면 기존 임베드를 수정한 뒤 원본을 삭제한다")
    void editsExistingBotEmbedThenDeletesOriginalForSameAuthor() {
        stubConvertedMessage("dkssud", "안녕", AVATAR_URL);
        given(incomingMessage.delete()).willReturn(deleteAction);
        MessageEmbed existingEmbed = new EmbedBuilder()
                .setAuthor("서버닉네임 (유저이름)", null, AVATAR_URL)
                .addField("gkgk", "하하", false)
                .setColor(EMBED_COLOR)
                .build();
        Message pastMessage = stubPastMessage(BOT_ID, List.of(existingEmbed));
        MessageEditAction editAction = mock(MessageEditAction.class);
        given(pastMessage.editMessage(any(MessageEditData.class))).willReturn(editAction);

        sut.onMessageReceived(event);

        InOrder inOrder = inOrder(editAction, deleteAction);
        inOrder.verify(editAction).complete();
        inOrder.verify(deleteAction).complete();
        ArgumentCaptor<MessageEditData> editCaptor = ArgumentCaptor.forClass(MessageEditData.class);
        verify(pastMessage).editMessage(editCaptor.capture());
        verify(channel, never()).sendMessage(any(MessageCreateData.class));

        List<MessageEmbed> editedEmbeds = editCaptor.getValue().getEmbeds();
        assertThat(editedEmbeds).hasSize(1);
        MessageEmbed updatedEmbed = editedEmbeds.getFirst();
        assertThat(updatedEmbed.getAuthor()).isNotNull();
        assertThat(updatedEmbed.getAuthor().getName()).isEqualTo("서버닉네임 (유저이름)");
        assertThat(updatedEmbed.getFields())
                .extracting(MessageEmbed.Field::getName, MessageEmbed.Field::getValue)
                .containsExactly(tuple("gkgk", "하하"), tuple("dkssud", "안녕"));
    }

    @Test
    @DisplayName("임베드 수정 요청이 실패하면 예외를 전파하지 않고 원본 메시지를 삭제하지 않는다")
    void doesNotDeleteOriginalWhenEditEmbedFails() {
        stubConvertedMessage("dkssud", "안녕", AVATAR_URL);
        MessageEmbed existingEmbed =
                new EmbedBuilder().setAuthor("서버닉네임 (유저이름)", null, AVATAR_URL).build();
        Message pastMessage = stubPastMessage(BOT_ID, List.of(existingEmbed));
        MessageEditAction editAction = mock(MessageEditAction.class);
        given(pastMessage.editMessage(any(MessageEditData.class))).willReturn(editAction);
        given(editAction.complete()).willThrow(new RuntimeException("edit failed"));

        assertThatCode(() -> sut.onMessageReceived(event)).doesNotThrowAnyException();
        verify(incomingMessage, never()).delete();
    }

    @Test
    @DisplayName("직전 메시지에 임베드가 없으면(notEmbed) 신규 임베드를 전송한 뒤 원본을 삭제한다")
    void sendsNewEmbedWhenPastMessageHasNoEmbed() {
        stubConvertedMessage("dkssud", "안녕", AVATAR_URL);
        given(incomingMessage.delete()).willReturn(deleteAction);
        Message pastMessage = stubPastMessage(BOT_ID, List.of());
        MessageCreateAction sendAction = stubSendMessage();

        sut.onMessageReceived(event);

        assertFallbackNewEmbedSent(pastMessage, sendAction, AVATAR_URL);
    }

    @Test
    @DisplayName("직전 메시지가 현재 봇이 작성한 메시지가 아니면(notMyBot) 신규 임베드를 전송한 뒤 원본을 삭제한다")
    void sendsNewEmbedWhenPastMessageIsNotFromSelfBot() {
        stubConvertedMessage("dkssud", "안녕", AVATAR_URL);
        given(incomingMessage.delete()).willReturn(deleteAction);
        MessageEmbed otherBotEmbed =
                new EmbedBuilder().setAuthor("서버닉네임 (유저이름)", null, AVATAR_URL).build();
        Message pastMessage = stubPastMessage(OTHER_USER_ID, List.of(otherBotEmbed));
        MessageCreateAction sendAction = stubSendMessage();

        sut.onMessageReceived(event);

        assertFallbackNewEmbedSent(pastMessage, sendAction, AVATAR_URL);
    }

    @Test
    @DisplayName("직전 봇 임베드의 작성자 이름이 다르면(diffName) 신규 임베드를 전송한 뒤 원본을 삭제한다")
    void sendsNewEmbedWhenPastEmbedHasDifferentAuthorName() {
        stubConvertedMessage("dkssud", "안녕", AVATAR_URL);
        given(incomingMessage.delete()).willReturn(deleteAction);
        MessageEmbed differentAuthorEmbed =
                new EmbedBuilder().setAuthor("다른닉네임 (다른유저)", null, AVATAR_URL).build();
        Message pastMessage = stubPastMessage(BOT_ID, List.of(differentAuthorEmbed));
        MessageCreateAction sendAction = stubSendMessage();

        sut.onMessageReceived(event);

        assertFallbackNewEmbedSent(pastMessage, sendAction, AVATAR_URL);
    }

    @Test
    @DisplayName("직전 봇 임베드에 작성자 정보가 없고 사용자 아바타가 null 이면 기본 아바타로 신규 임베드를 전송한다")
    void fallsBackToDefaultAvatarWhenPastEmbedHasNoAuthor() {
        stubConvertedMessage("dkssud", "안녕", null);
        given(author.getDefaultAvatarUrl()).willReturn(DEFAULT_AVATAR_URL);
        given(incomingMessage.delete()).willReturn(deleteAction);
        MessageEmbed noAuthorEmbed = new EmbedBuilder().setDescription("작성자 없음").build();
        Message pastMessage = stubPastMessage(BOT_ID, List.of(noAuthorEmbed));
        MessageCreateAction sendAction = stubSendMessage();

        sut.onMessageReceived(event);

        assertFallbackNewEmbedSent(pastMessage, sendAction, DEFAULT_AVATAR_URL);
    }

    @Test
    @DisplayName("신규 임베드 전송 요청이 실패하면 예외를 전파하지 않고 원본 메시지를 삭제하지 않는다")
    void doesNotDeleteOriginalWhenSendEmbedFails() {
        stubConvertedMessage("dkssud", "안녕", AVATAR_URL);
        stubPastMessage(BOT_ID, List.of());
        MessageCreateAction sendAction = stubSendMessage();
        given(sendAction.complete()).willThrow(new RuntimeException("send failed"));

        assertThatCode(() -> sut.onMessageReceived(event)).doesNotThrowAnyException();
        verify(incomingMessage, never()).delete();
    }

    @Test
    @DisplayName("임베드 대체 성공 후 원본 메시지 삭제가 실패해도 예외를 전파하지 않는다")
    void doesNotThrowWhenDeleteOriginalFailsAfterReplacement() {
        stubConvertedMessage("dkssud", "안녕", AVATAR_URL);
        given(incomingMessage.delete()).willReturn(deleteAction);
        given(deleteAction.complete()).willThrow(new RuntimeException("delete failed"));
        stubPastMessage(BOT_ID, List.of());
        MessageCreateAction sendAction = stubSendMessage();

        assertThatCode(() -> sut.onMessageReceived(event)).doesNotThrowAnyException();
        verify(sendAction).complete();
        verify(deleteAction).complete();
    }

    @Test
    @DisplayName("생성자는 필수 UseCase 의존성이 null 이면 NullPointerException 을 발생시킨다")
    void rejectsNullDependenciesInConstructor() {
        assertThatThrownBy(() -> new MessageListener(null, checkIgnoreUserUseCase))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new MessageListener(convertMessageUseCase, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("빈 채널의 첫 변환 메시지도 예외 없이 신규 임베드로 대체된다")
    void sendsNewEmbedWithoutCrashingInEmptyChannel() {
        FakeDiscordChannel fakeChannel = new FakeDiscordChannel(GUILD_ID, CHANNEL_ID, BOT_ID);
        stubRealAuthor("유저이름", "서버닉네임", AVATAR_URL);
        stubConversion("dkssud", "안녕");
        Message incoming = fakeChannel.postUserMessage(author, "dkssud");

        sut.onMessageReceived(fakeChannel.eventFor(incoming, member));
        fakeChannel.drainAsyncQueue();

        assertThat(fakeChannel.messages()).hasSize(1).doesNotContain(incoming);
        assertThat(fakeChannel.allBotEmbedFields())
                .extracting(MessageEmbed.Field::getName, MessageEmbed.Field::getValue)
                .containsExactly(tuple("dkssud", "안녕"));
    }

    @Test
    @DisplayName("동일 사용자가 연속으로 메시지를 보내도 이전 변환 내용이 덮어쓰기로 유실되지 않는다")
    void preservesAllMessagesWhenSameAuthorSendsConsecutively() {
        FakeDiscordChannel fakeChannel = new FakeDiscordChannel(GUILD_ID, CHANNEL_ID, BOT_ID);
        stubRealAuthor("유저이름", "서버닉네임", AVATAR_URL);
        stubConversion("dkssud", "안녕");
        stubConversion("qksrkq", "반갑");
        fakeChannel.postBotEmbed(buildAuthorEmbed("gkgk", "하하"));

        Message first = fakeChannel.postUserMessage(author, "dkssud");
        sut.onMessageReceived(fakeChannel.eventFor(first, member));
        Message second = fakeChannel.postUserMessage(author, "qksrkq");
        sut.onMessageReceived(fakeChannel.eventFor(second, member));
        fakeChannel.drainAsyncQueue();

        assertThat(fakeChannel.messages()).doesNotContain(first, second);
        assertThat(fakeChannel.allBotEmbedFields())
                .extracting(MessageEmbed.Field::getName, MessageEmbed.Field::getValue)
                .containsExactly(tuple("gkgk", "하하"), tuple("dkssud", "안녕"), tuple("qksrkq", "반갑"));
    }

    @Test
    @DisplayName("신규 임베드 전송이 Discord 오류로 실패하면 사용자 원본 메시지가 삭제되지 않는다")
    void preservesOriginalMessageWhenSendEmbedFails() {
        FakeDiscordChannel fakeChannel = new FakeDiscordChannel(GUILD_ID, CHANNEL_ID, BOT_ID);
        stubRealAuthor("유저이름", "서버닉네임", AVATAR_URL);
        stubConversion("dkssud", "안녕");
        fakeChannel.postUserMessage(mock(User.class), "이전 일반 메시지");
        Message incoming = fakeChannel.postUserMessage(author, "dkssud");
        fakeChannel.failSendWith(new RuntimeException("Discord 503"));

        sut.onMessageReceived(fakeChannel.eventFor(incoming, member));
        fakeChannel.drainAsyncQueue();

        assertThat(fakeChannel.messages()).contains(incoming);
    }

    @Test
    @DisplayName("기존 임베드 수정이 Discord 오류로 실패하면 사용자 원본 메시지가 삭제되지 않는다")
    void preservesOriginalMessageWhenEditEmbedFails() {
        FakeDiscordChannel fakeChannel = new FakeDiscordChannel(GUILD_ID, CHANNEL_ID, BOT_ID);
        stubRealAuthor("유저이름", "서버닉네임", AVATAR_URL);
        stubConversion("dkssud", "안녕");
        fakeChannel.postBotEmbed(buildAuthorEmbed("gkgk", "하하"));
        Message incoming = fakeChannel.postUserMessage(author, "dkssud");
        fakeChannel.failEditWith(new RuntimeException("Discord 503"));

        sut.onMessageReceived(fakeChannel.eventFor(incoming, member));
        fakeChannel.drainAsyncQueue();

        assertThat(fakeChannel.messages()).contains(incoming);
    }

    private MessageEmbed buildAuthorEmbed(String before, String after) {
        return new EmbedBuilder()
                .setAuthor("서버닉네임 (유저이름)", null, AVATAR_URL)
                .addField(before, after, false)
                .setColor(EMBED_COLOR)
                .build();
    }

    private void stubRealAuthor(String effectiveName, String nickname, String avatarUrl) {
        given(author.getIdLong()).willReturn(USER_ID);
        given(author.isBot()).willReturn(false);
        given(author.getEffectiveName()).willReturn(effectiveName);
        given(author.getAvatarUrl()).willReturn(avatarUrl);
        given(member.getEffectiveName()).willReturn(nickname);
        given(checkIgnoreUserUseCase.execute(new CheckIgnoreUserQuery(USER_ID, CHANNEL_ID)))
                .willReturn(false);
    }

    private void stubConversion(String before, String after) {
        given(convertMessageUseCase.execute(new ConvertMessageCommand(before, GUILD_ID, CHANNEL_ID, "서버닉네임", "유저이름")))
                .willReturn(new ConvertMessageResult(before, after, true));
    }

    private void stubBaseEvent(
            String guildName, String channelName, Member eventMember, String effectiveName, String rawContent) {
        given(event.getGuild()).willReturn(guild);
        given(guild.getName()).willReturn(guildName);
        given(event.getChannel()).willReturn(channel);
        given(channel.getName()).willReturn(channelName);
        given(event.getMember()).willReturn(eventMember);
        given(event.getAuthor()).willReturn(author);
        given(author.getEffectiveName()).willReturn(effectiveName);
        given(event.getMessage()).willReturn(incomingMessage);
        given(incomingMessage.getContentRaw()).willReturn(rawContent);
    }

    private void stubConvertableChecks(String rawContent, boolean ignored) {
        stubBaseEvent("테스트길드", "일반", member, "유저이름", rawContent);
        given(member.getEffectiveName()).willReturn("서버닉네임");
        given(event.isFromType(ChannelType.PRIVATE)).willReturn(false);
        given(author.isBot()).willReturn(false);
        given(author.getIdLong()).willReturn(USER_ID);
        given(channel.getIdLong()).willReturn(CHANNEL_ID);
        given(checkIgnoreUserUseCase.execute(new CheckIgnoreUserQuery(USER_ID, CHANNEL_ID)))
                .willReturn(ignored);
    }

    private void stubConvertedMessage(String before, String after, String avatarUrl) {
        stubConvertableChecks(before, false);
        given(guild.getIdLong()).willReturn(GUILD_ID);
        given(convertMessageUseCase.execute(new ConvertMessageCommand(before, GUILD_ID, CHANNEL_ID, "서버닉네임", "유저이름")))
                .willReturn(new ConvertMessageResult(before, after, true));
        given(incomingMessage.getAuthor()).willReturn(author);
        given(incomingMessage.getIdLong()).willReturn(INCOMING_MESSAGE_ID);
        given(author.getAvatarUrl()).willReturn(avatarUrl);
    }

    private Message stubPastMessage(String pastAuthorId, List<MessageEmbed> embeds) {
        MessageHistory history = mock(MessageHistory.class);
        @SuppressWarnings("unchecked")
        RestAction<List<Message>> retrieveAction = mock(RestAction.class);
        Message pastMessage = mock(Message.class);
        User pastAuthor = mock(User.class);
        JDA jda = mock(JDA.class);
        SelfUser selfUser = mock(SelfUser.class);

        given(channel.getHistory()).willReturn(history);
        given(history.retrievePast(5)).willReturn(retrieveAction);
        given(retrieveAction.complete()).willReturn(List.of(incomingMessage, pastMessage));
        given(event.getJDA()).willReturn(jda);
        given(jda.getSelfUser()).willReturn(selfUser);
        given(selfUser.getId()).willReturn(BOT_ID);
        given(pastMessage.getIdLong()).willReturn(PAST_MESSAGE_ID);
        given(pastMessage.getAuthor()).willReturn(pastAuthor);
        given(pastAuthor.getId()).willReturn(pastAuthorId);
        given(pastMessage.getEmbeds()).willReturn(embeds);
        return pastMessage;
    }

    private MessageCreateAction stubSendMessage() {
        MessageCreateAction sendAction = mock(MessageCreateAction.class);
        given(channel.sendMessage(any(MessageCreateData.class))).willReturn(sendAction);
        return sendAction;
    }

    private void assertFallbackNewEmbedSent(
            Message pastMessage, MessageCreateAction sendAction, String expectedAvatarUrl) {
        InOrder inOrder = inOrder(sendAction, deleteAction);
        inOrder.verify(sendAction).complete();
        inOrder.verify(deleteAction).complete();
        verify(pastMessage, never()).editMessage(any(MessageEditData.class));
        ArgumentCaptor<MessageCreateData> createCaptor = ArgumentCaptor.forClass(MessageCreateData.class);
        verify(channel).sendMessage(createCaptor.capture());

        List<MessageEmbed> embeds = createCaptor.getValue().getEmbeds();
        assertThat(embeds).hasSize(1);
        MessageEmbed embed = embeds.getFirst();
        assertThat(embed.getAuthor()).isNotNull();
        assertThat(embed.getAuthor().getName()).isEqualTo("서버닉네임 (유저이름)");
        assertThat(embed.getAuthor().getIconUrl()).isEqualTo(expectedAvatarUrl);
        assertThat(embed.getColor()).isEqualTo(EMBED_COLOR);
        assertThat(embed.getFields())
                .extracting(MessageEmbed.Field::getName, MessageEmbed.Field::getValue)
                .containsExactly(tuple("dkssud", "안녕"));
    }
}
