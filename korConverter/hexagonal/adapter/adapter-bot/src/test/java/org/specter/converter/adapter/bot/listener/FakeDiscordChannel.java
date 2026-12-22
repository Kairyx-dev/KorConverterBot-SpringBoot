package org.specter.converter.adapter.bot.listener;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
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

/// Discord 채널 상태와 동기(`.complete()`)·비동기(`.queue()`) REST 호출 인터리빙을 재현하는 테스트용 인메모리 채널.
final class FakeDiscordChannel {

    private final String botId;
    private final List<Message> messages = new ArrayList<>();
    private final Deque<Runnable> deferredAsyncQueue = new ArrayDeque<>();
    private final MessageChannelUnion channel;
    private final Guild guild;
    private final JDA jda;
    private long nextMessageId = 1000L;
    private RuntimeException sendFailure;
    private RuntimeException editFailure;

    FakeDiscordChannel(long guildId, long channelId, String botId) {
        this.botId = botId;
        this.channel = mock(MessageChannelUnion.class);
        this.guild = mock(Guild.class);
        this.jda = mock(JDA.class);

        SelfUser selfUser = mock(SelfUser.class);
        lenient().when(jda.getSelfUser()).thenReturn(selfUser);
        lenient().when(selfUser.getId()).thenReturn(botId);

        lenient().when(guild.getIdLong()).thenReturn(guildId);
        lenient().when(guild.getName()).thenReturn("테스트길드");

        lenient().when(channel.getIdLong()).thenReturn(channelId);
        lenient().when(channel.getName()).thenReturn("일반");

        MessageHistory history = mock(MessageHistory.class);
        @SuppressWarnings("unchecked")
        RestAction<List<Message>> retrieveAction = mock(RestAction.class);
        lenient().when(channel.getHistory()).thenReturn(history);
        lenient().when(history.retrievePast(5)).thenReturn(retrieveAction);
        lenient().when(retrieveAction.complete()).thenAnswer(invocation -> snapshotLatest(5));

        lenient().when(channel.sendMessage(any(MessageCreateData.class))).thenAnswer(invocation -> {
            MessageCreateData data = invocation.getArgument(0);
            return buildSendAction(List.copyOf(data.getEmbeds()));
        });
    }

    void failSendWith(RuntimeException failure) {
        this.sendFailure = failure;
    }

    void failEditWith(RuntimeException failure) {
        this.editFailure = failure;
    }

    Message postUserMessage(User author, String content) {
        long id = nextMessageId++;
        Message msg = mock(Message.class);
        lenient().when(msg.getIdLong()).thenReturn(id);
        lenient().when(msg.getId()).thenReturn(Long.toString(id));
        lenient().when(msg.getAuthor()).thenReturn(author);
        lenient().when(msg.getContentRaw()).thenReturn(content);
        lenient().when(msg.getContentDisplay()).thenReturn(content);
        lenient().when(msg.getEmbeds()).thenReturn(List.of());

        @SuppressWarnings("unchecked")
        AuditableRestAction<Void> deleteAction = mock(AuditableRestAction.class);
        lenient().when(msg.delete()).thenReturn(deleteAction);
        lenient().when(deleteAction.complete()).thenAnswer(invocation -> {
            messages.removeIf(item -> item.getIdLong() == id);
            return null;
        });

        messages.add(msg);
        return msg;
    }

    Message postBotEmbed(MessageEmbed embed) {
        return appendBotEmbedMessage(List.of(embed));
    }

    MessageReceivedEvent eventFor(Message message, Member member) {
        User messageAuthor = message.getAuthor();
        long messageId = message.getIdLong();
        String messageIdString = message.getId();
        MessageReceivedEvent event = mock(MessageReceivedEvent.class);
        lenient().when(event.getGuild()).thenReturn(guild);
        lenient().when(event.getChannel()).thenReturn(channel);
        lenient().when(event.getJDA()).thenReturn(jda);
        lenient().when(event.getMember()).thenReturn(member);
        lenient().when(event.getAuthor()).thenReturn(messageAuthor);
        lenient().when(event.getMessage()).thenReturn(message);
        lenient().when(event.getMessageIdLong()).thenReturn(messageId);
        lenient().when(event.getMessageId()).thenReturn(messageIdString);
        lenient().when(event.isFromType(ChannelType.PRIVATE)).thenReturn(false);
        return event;
    }

    void drainAsyncQueue() {
        while (!deferredAsyncQueue.isEmpty()) {
            deferredAsyncQueue.pollFirst().run();
        }
    }

    List<Message> messages() {
        return List.copyOf(messages);
    }

    List<MessageEmbed.Field> allBotEmbedFields() {
        return messages.stream()
                .filter(msg -> botId.equals(msg.getAuthor().getId()))
                .flatMap(msg -> msg.getEmbeds().stream())
                .flatMap(embed -> embed.getFields().stream())
                .toList();
    }

    private List<Message> snapshotLatest(int limit) {
        List<Message> latest = new ArrayList<>();
        for (int i = messages.size() - 1; i >= 0 && latest.size() < limit; i--) {
            latest.add(messages.get(i));
        }
        return List.copyOf(latest);
    }

    private MessageCreateAction buildSendAction(List<MessageEmbed> embeds) {
        MessageCreateAction action = mock(MessageCreateAction.class);
        lenient().when(action.complete()).thenAnswer(invocation -> {
            if (sendFailure != null) {
                throw sendFailure;
            }
            return appendBotEmbedMessage(embeds);
        });
        lenient()
                .doAnswer(invocation -> {
                    @SuppressWarnings("unchecked")
                    Consumer<Message> success = invocation.getArgument(0);
                    @SuppressWarnings("unchecked")
                    Consumer<Throwable> failure = invocation.getArgument(1);
                    deferredAsyncQueue.addLast(() -> {
                        if (sendFailure != null) {
                            failure.accept(sendFailure);
                            return;
                        }
                        Message created = appendBotEmbedMessage(embeds);
                        success.accept(created);
                    });
                    return null;
                })
                .when(action)
                .queue(any(), any());
        return action;
    }

    private Message appendBotEmbedMessage(List<MessageEmbed> initialEmbeds) {
        long id = nextMessageId++;
        AtomicReference<List<MessageEmbed>> embedsRef = new AtomicReference<>(List.copyOf(initialEmbeds));
        User botAuthor = mock(User.class);
        lenient().when(botAuthor.getId()).thenReturn(botId);

        Message botMessage = mock(Message.class);
        lenient().when(botMessage.getIdLong()).thenReturn(id);
        lenient().when(botMessage.getId()).thenReturn(Long.toString(id));
        lenient().when(botMessage.getAuthor()).thenReturn(botAuthor);
        lenient().when(botMessage.getEmbeds()).thenAnswer(invocation -> embedsRef.get());

        lenient().when(botMessage.editMessage(any(MessageEditData.class))).thenAnswer(invocation -> {
            MessageEditData data = invocation.getArgument(0);
            List<MessageEmbed> nextEmbeds = List.copyOf(data.getEmbeds());
            return buildEditAction(botMessage, embedsRef, nextEmbeds);
        });

        messages.add(botMessage);
        return botMessage;
    }

    private MessageEditAction buildEditAction(
            Message target, AtomicReference<List<MessageEmbed>> embedsRef, List<MessageEmbed> nextEmbeds) {
        MessageEditAction action = mock(MessageEditAction.class);
        lenient().when(action.complete()).thenAnswer(invocation -> {
            if (editFailure != null) {
                throw editFailure;
            }
            embedsRef.set(nextEmbeds);
            return target;
        });
        lenient()
                .doAnswer(invocation -> {
                    @SuppressWarnings("unchecked")
                    Consumer<Message> success = invocation.getArgument(0);
                    @SuppressWarnings("unchecked")
                    Consumer<Throwable> failure = invocation.getArgument(1);
                    deferredAsyncQueue.addLast(() -> {
                        if (editFailure != null) {
                            failure.accept(editFailure);
                            return;
                        }
                        embedsRef.set(nextEmbeds);
                        success.accept(target);
                    });
                    return null;
                })
                .when(action)
                .queue(any(), any());
        return action;
    }
}
