package org.specter.converter.adapter.bot.listener;

import java.awt.Color;
import java.util.Objects;
import java.util.Optional;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.entities.MessageHistory;
import net.dv8tion.jda.api.entities.User;
import net.dv8tion.jda.api.entities.channel.ChannelType;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import net.dv8tion.jda.api.utils.messages.MessageEditBuilder;
import net.dv8tion.jda.api.utils.messages.MessageEditData;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.specter.converter.adapter.bot.entity.UnEditableMessageException;
import org.specter.converter.application.dto.command.ConvertMessageCommand;
import org.specter.converter.application.dto.query.CheckIgnoreUserQuery;
import org.specter.converter.application.dto.result.ConvertMessageResult;
import org.specter.converter.application.port.input.CheckIgnoreUserUseCase;
import org.specter.converter.application.port.input.ConvertMessageUseCase;

/// Discord 채널 수신 메시지를 감지해 영타→한글 변환 UseCase를 호출하고 Embed로 재게시하는 인바운드 어댑터.
///
/// ## 헥사고날 경계 계약
/// - **Input Port 전용 의존**: `:domain` 모델·서비스·예외와 `:adapter-persistence`에 일절 의존하지 않으며,
///   오직 `:application`의 [CheckIgnoreUserUseCase]·[ConvertMessageUseCase]와 원시 타입 DTO만 호출한다.
/// - **Discord API 격리**: DM·봇 메시지 필터링, 직전 Embed 동기 편집([UnEditableMessageException] 시
///   신규 Embed 동기 전송) 완료 후 원본 메시지 삭제 등 JDA 플랫폼 종속 처리는 이 리스너 내부에만 격리한다.
/// - **트랜잭션 비개시**: 리스너 내부에서 트랜잭션을 시작하지 않으며, 각 UseCase 호출이
///   `configuration` 모듈에서 조립된 독립 관측·트랜잭션 경계로 실행된다.
public class MessageListener extends ListenerAdapter {

    private static final Logger log = LoggerFactory.getLogger(MessageListener.class);

    private final ConvertMessageUseCase convertMessageUseCase;
    private final CheckIgnoreUserUseCase checkIgnoreUserUseCase;

    /// 메시지 변환 및 제외 사용자 조회 Input Port를 주입받아 리스너를 생성한다.
    ///
    /// @param convertMessageUseCase  영타→한글 변환 및 감사 로그 기록 UseCase
    /// @param checkIgnoreUserUseCase 채널별 변환 제외 사용자 조회 UseCase
    public MessageListener(ConvertMessageUseCase convertMessageUseCase, CheckIgnoreUserUseCase checkIgnoreUserUseCase) {
        this.convertMessageUseCase = Objects.requireNonNull(convertMessageUseCase, "convertMessageUseCase");
        this.checkIgnoreUserUseCase = Objects.requireNonNull(checkIgnoreUserUseCase, "checkIgnoreUserUseCase");
    }

    @Override
    public void onMessageReceived(MessageReceivedEvent event) {
        log.atInfo()
                .addKeyValue("guild", event.getGuild().getName())
                .addKeyValue("channel", event.getChannel().getName())
                .addKeyValue("nickName", getNickNameOrUserName(event))
                .addKeyValue("effectiveName", event.getAuthor().getEffectiveName())
                .addKeyValue("content", event.getMessage().getContentRaw())
                .log("Original Message");

        if (!isConvertableEvent(event)) {
            return;
        }

        convertAndSend(event);
    }

    private boolean isConvertableEvent(MessageReceivedEvent event) {
        if (event.isFromType(ChannelType.PRIVATE)) {
            log.atInfo()
                    .addKeyValue("author.nickname", getNickNameOrUserName(event))
                    .addKeyValue("author.effectiveName", event.getAuthor().getEffectiveName())
                    .addKeyValue("content", event.getMessage().getContentDisplay())
                    .log("Message from Private Channel");
            return false;
        }

        if (event.getAuthor().isBot()) {
            return false;
        }

        long userId = event.getAuthor().getIdLong();
        long channelId = event.getChannel().getIdLong();

        if (checkIgnoreUserUseCase.execute(new CheckIgnoreUserQuery(userId, channelId))) {
            log.atInfo()
                    .addKeyValue("userId", userId)
                    .addKeyValue("channelId", channelId)
                    .log("this is ignored user");
            return false;
        }

        return true;
    }

    private void convertAndSend(MessageReceivedEvent event) {
        String before = event.getMessage().getContentRaw();

        ConvertMessageResult result = convertMessageUseCase.execute(new ConvertMessageCommand(
                before,
                event.getGuild().getIdLong(),
                event.getChannel().getIdLong(),
                getNickNameOrUserName(event),
                event.getAuthor().getEffectiveName()));

        if (!result.converted()) {
            return;
        }

        String after = result.convertedMessage();
        User author = event.getMessage().getAuthor();
        String avatarUrl = Optional.ofNullable(author.getAvatarUrl()).orElse(author.getDefaultAvatarUrl());
        String authorName = "%s (%s)".formatted(getNickNameOrUserName(event), author.getEffectiveName());

        log.atInfo().addKeyValue("before", before).addKeyValue("after", after).log("Parsing");
        try {
            try {
                editEmbed(authorName, before, after, event);
            } catch (UnEditableMessageException e) {
                log.atInfo().addKeyValue("cause.message", e.getMessage()).log("Can not edit past message");
                sendEmbed(authorName, avatarUrl, before, after, event);
            }
        } catch (RuntimeException e) {
            log.atError()
                    .setCause(e)
                    .addKeyValue("after", after)
                    .addKeyValue("authorName", authorName)
                    .addKeyValue("avatarUrl", avatarUrl)
                    .log("Error when replacing message");
            return;
        }

        deleteOriginal(event, after, authorName);
    }

    private void deleteOriginal(MessageReceivedEvent event, String after, String authorName) {
        try {
            event.getMessage().delete().complete();
        } catch (RuntimeException e) {
            log.atError()
                    .setCause(e)
                    .addKeyValue("after", after)
                    .addKeyValue("authorName", authorName)
                    .log("Error when deleting original message");
        }
    }

    private void sendEmbed(
            String authorName, String avatarUrl, String before, String after, MessageReceivedEvent event) {
        MessageEmbed embed = new EmbedBuilder()
                .setAuthor(authorName, null, avatarUrl)
                .addField(before, after, false)
                .setColor(new Color(255, 216, 228))
                .build();
        MessageCreateData data = new MessageCreateBuilder().setEmbeds(embed).build();

        event.getChannel().sendMessage(data).complete();
    }

    private void editEmbed(String authorName, String before, String after, MessageReceivedEvent event)
            throws UnEditableMessageException {
        MessageHistory history = event.getChannel().getHistory();
        long incomingMessageId = event.getMessage().getIdLong();
        Message message = history.retrievePast(5).complete().stream()
                .filter(past -> past.getIdLong() != incomingMessageId)
                .findFirst()
                .orElseThrow(UnEditableMessageException::noPastMessage);

        boolean isMyBot =
                event.getJDA().getSelfUser().getId().equals(message.getAuthor().getId());

        if (message.getEmbeds().isEmpty()) {
            throw UnEditableMessageException.notEmbed();
        }

        if (!isMyBot) {
            throw UnEditableMessageException.notMyBot();
        }

        MessageEmbed existEmbed = message.getEmbeds().getFirst();
        if (Optional.ofNullable(existEmbed.getAuthor())
                .map(MessageEmbed.AuthorInfo::getName)
                .filter(name -> name.equals(authorName))
                .isEmpty()) {
            throw UnEditableMessageException.diffName();
        }

        MessageEmbed embed =
                new EmbedBuilder(existEmbed).addField(before, after, false).build();
        MessageEditData data = new MessageEditBuilder().setEmbeds(embed).build();

        message.editMessage(data).complete();
    }

    private String getNickNameOrUserName(MessageReceivedEvent event) {
        return event.getMember() != null
                ? event.getMember().getEffectiveName()
                : event.getAuthor().getEffectiveName();
    }
}
