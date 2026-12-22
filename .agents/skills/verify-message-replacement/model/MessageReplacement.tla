------------------------- MODULE MessageReplacement -------------------------
(***************************************************************************)
(* Formal model of KorConverterBot's Discord message-replacement protocol. *)
(*                                                                         *)
(* Covered code (sync commit 409e2c2546e58b666edd0f29954f08e1735368b1):    *)
(*   - korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/       *)
(*     specter/converter/adapter/bot/listener/MessageListener.java         *)
(*       * onMessageReceived (lines 55-69)                                 *)
(*       * isConvertableEvent (lines 71-97)                                *)
(*       * convertAndSend (lines 99-126)                                   *)
(*       * sendEmbed (lines 128-149)                                       *)
(*       * editEmbed (lines 151-189)                                       *)
(*   - .../entity/UnEditableMessageException.java                          *)
(*       * notEmbed, notMyBot, diffName                                    *)
(*   - .../configuration/BotAutoConfiguration.java                         *)
(*       * jda() (lines 72-95: JDABuilder.createDefault uses single-thread *)
(*         InterfacedEventManager; RestAction.queue() runs asynchronously) *)
(*                                                                         *)
(* Atomicity mapping:                                                      *)
(*   - Single JDA Gateway event thread runs onMessageReceived one event    *)
(*     at a time.                                                          *)
(*   - Synchronous Discord REST calls (.complete()):                       *)
(*       1) event.getMessage().delete().complete()  [line 120]             *)
(*       2) history.retrievePast(5).complete()      [line 154]             *)
(*   - Asynchronous Discord REST calls (.queue()):                         *)
(*       3) channel.sendMessage(data).onErrorMap(...).queue() [lines 137-148] *)
(*       4) message.editMessage(data).onErrorMap(...).queue() [lines 179-188] *)
(***************************************************************************)

EXTENDS Naturals, Sequences, FiniteSets, TLC

CONSTANTS
    Authors,        \* Distinct Discord authors, e.g. {"Alice", "Bob"}
    MaxMsgs,        \* Maximum user messages posted per trace, e.g. 2
    AllowAsyncFail  \* TRUE to model Discord API errors swallowed by onErrorMap

VARIABLES
    channel,          \* Sequence of Discord messages in channel (oldest -> newest)
    pendingEvents,    \* FIFO queue of MESSAGE_CREATE msg ids awaiting onMessageReceived
    nextMsgId,        \* Next user message id to allocate (1..MaxMsgs)
    nextEmbedId,      \* Next bot embed id to allocate (101..)
    msgAuthor,        \* Function: msgId -> author (for posted user messages)
    msgConv,          \* Function: msgId -> BOOLEAN (ConvertMessageResult.converted())
    listenerPc,       \* "idle" | "delete_orig" | "retrieve_past"
    activeMsg,        \* Current msgId being processed by MessageListener (0 if idle)
    inFlight,         \* Set of async RestAction.queue() requests not yet finished
    deletedMsgs,      \* Set of user msgIds deleted at MessageListener.java:120
    crashedMsgs,      \* Set of user msgIds lost to uncaught NoSuchElementException (:154)
    droppedAsyncMsgs, \* Set of user msgIds whose async send/edit failed in onErrorMap
    badEditAttempted  \* TRUE if editEmbed ever queued an edit on a non-bot_embed message

vars == <<
    channel, pendingEvents, nextMsgId, nextEmbedId,
    msgAuthor, msgConv, listenerPc, activeMsg,
    inFlight, deletedMsgs, crashedMsgs, droppedAsyncMsgs, badEditAttempted
>>

\* Realistic pre-existing Discord channel states before new messages arrive:
\*   1. Empty channel (brand-new channel)
\*   2. Prior normal user message (triggers UnEditableMessageException.notEmbed)
\*   3. Prior bot embed for Alice (allows editEmbed for Alice, diffName for Bob)
\*   4. Prior embed from another bot for Alice (triggers UnEditableMessageException.notMyBot)
SeedChannels == {
    << >>,
    << [id |-> 0, kind |-> "user", author |-> "Bob", fields |-> {}] >>,
    << [id |-> 0, kind |-> "bot_embed", author |-> "Alice", fields |-> {0}] >>,
    << [id |-> 0, kind |-> "other_bot_embed", author |-> "Alice", fields |-> {0}] >>
}

\* Helper: remove the message with id == mid from sequence seq
RemoveById(seq, mid) ==
    SelectSeq(seq, LAMBDA item: item.id # mid)

\* Helper: replace fields of the embed message with id == tid in sequence seq
ReplaceEmbedFields(seq, tid, newFields) ==
    [i \in 1..Len(seq) |->
        IF seq[i].id = tid
        THEN [seq[i] EXCEPT !.fields = newFields]
        ELSE seq[i]]

\* Mirrors MessageListener.editEmbed guards (lines 156-173):
\*   - !message.getEmbeds().isEmpty()     (line 159 -> notEmbed)
\*   - isMyBot                            (lines 156-157, 163 -> notMyBot)
\*   - existEmbed.getAuthor().getName().equals(authorName) (lines 168-173 -> diffName)
HasEmbed(msg)              == msg.kind \in {"bot_embed", "other_bot_embed"}
IsMyBot(msg)               == msg.kind = "bot_embed"
MatchesAuthor(msg, author) == msg.author = author

CanEditTop(msg, author) ==
    HasEmbed(msg) /\ IsMyBot(msg) /\ MatchesAuthor(msg, author)

Init ==
    /\ channel \in SeedChannels
    /\ pendingEvents = << >>
    /\ nextMsgId = 1
    /\ nextEmbedId = 101
    /\ msgAuthor = [m \in {} |-> "Alice"]
    /\ msgConv = [m \in {} |-> FALSE]
    /\ listenerPc = "idle"
    /\ activeMsg = 0
    /\ inFlight = {}
    /\ deletedMsgs = {}
    /\ crashedMsgs = {}
    /\ droppedAsyncMsgs = {}
    /\ badEditAttempted = FALSE

-----------------------------------------------------------------------------
(* Actions                                                                 *)
-----------------------------------------------------------------------------

\* A guild user posts a message in Discord; Discord appends it and queues MESSAGE_CREATE.
UserPostsMessage ==
    /\ nextMsgId <= MaxMsgs
    /\ \E author \in Authors, conv \in BOOLEAN :
       LET mid == nextMsgId
           entry == [id |-> mid, kind |-> "user", author |-> author, fields |-> {}]
       IN
       /\ channel' = Append(channel, entry)
       /\ pendingEvents' = Append(pendingEvents, mid)
       /\ nextMsgId' = nextMsgId + 1
       /\ msgAuthor' = msgAuthor @@ (mid :> author)
       /\ msgConv' = msgConv @@ (mid :> conv)
       /\ UNCHANGED <<nextEmbedId, listenerPc, activeMsg, inFlight,
                      deletedMsgs, crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\* MessageListener.onMessageReceived (lines 55-68) + isConvertableEvent (lines 71-97)
\* + convertAndSend (lines 100-111):
\*   Case A: !result.converted() (or skipped by isConvertableEvent) -> returns without deleting.
ListenerSkipsUnconverted ==
    /\ listenerPc = "idle"
    /\ Len(pendingEvents) > 0
    /\ LET mid == Head(pendingEvents) IN
       /\ msgConv[mid] = FALSE
       /\ pendingEvents' = Tail(pendingEvents)
       /\ UNCHANGED <<channel, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                      listenerPc, activeMsg, inFlight, deletedMsgs,
                      crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\*   Case B: result.converted() == TRUE -> advances to line 120 delete().complete().
ListenerAcceptsConvertible ==
    /\ listenerPc = "idle"
    /\ Len(pendingEvents) > 0
    /\ LET mid == Head(pendingEvents) IN
       /\ msgConv[mid] = TRUE
       /\ pendingEvents' = Tail(pendingEvents)
       /\ listenerPc' = "delete_orig"
       /\ activeMsg' = mid
       /\ UNCHANGED <<channel, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                      inFlight, deletedMsgs, crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\* MessageListener.convertAndSend line 120:
\*   event.getMessage().delete().complete();
\* Synchronously removes the user's original message from Discord.
ListenerDeletesOriginal ==
    /\ listenerPc = "delete_orig"
    /\ channel' = RemoveById(channel, activeMsg)
    /\ deletedMsgs' = deletedMsgs \cup {activeMsg}
    /\ listenerPc' = "retrieve_past"
    /\ UNCHANGED <<pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                   activeMsg, inFlight, crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\* MessageListener.editEmbed line 154:
\*   Message message = history.retrievePast(5).complete().getFirst();
\* When channel is empty after deletion, List.getFirst() throws NoSuchElementException,
\* which escapes catch (UnEditableMessageException) at line 122.
ListenerCrashesOnEmptyChannel ==
    /\ listenerPc = "retrieve_past"
    /\ Len(channel) = 0
    /\ crashedMsgs' = crashedMsgs \cup {activeMsg}
    /\ listenerPc' = "idle"
    /\ activeMsg' = 0
    /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                   inFlight, deletedMsgs, droppedAsyncMsgs, badEditAttempted>>

\* MessageListener.editEmbed lines 154-188:
\*   Top message passes CanEditTop(top, author).
\*   Captures snapshot (top.fields \cup {mid}) via EmbedBuilder(existEmbed).addField(...)
\*   and queues ASYNC message.editMessage(data).onErrorMap(...).queue().
ListenerQueuesEditEmbed ==
    /\ listenerPc = "retrieve_past"
    /\ Len(channel) > 0
    /\ LET top == channel[Len(channel)]
           mid == activeMsg
           author == msgAuthor[mid]
       IN
       /\ CanEditTop(top, author)
       /\ inFlight' = inFlight \cup {
              [op |-> "edit", targetId |-> top.id, author |-> author,
               newFields |-> top.fields \cup {mid}, msg |-> mid]
          }
       /\ badEditAttempted' = (badEditAttempted \/ (top.kind # "bot_embed"))
       /\ listenerPc' = "idle"
       /\ activeMsg' = 0
       /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                      deletedMsgs, crashedMsgs, droppedAsyncMsgs>>

\* MessageListener.editEmbed lines 159-173 -> catch (UnEditableMessageException) line 122
\* -> sendEmbed lines 128-149:
\*   Top message fails CanEditTop(top, author).
\*   Queues ASYNC channel.sendMessage(data).onErrorMap(...).queue().
ListenerQueuesSendEmbed ==
    /\ listenerPc = "retrieve_past"
    /\ Len(channel) > 0
    /\ LET top == channel[Len(channel)]
           mid == activeMsg
           author == msgAuthor[mid]
       IN
       /\ ~CanEditTop(top, author)
       /\ inFlight' = inFlight \cup {
              [op |-> "send", targetId |-> 0, author |-> author,
               newFields |-> {mid}, msg |-> mid]
          }
       /\ listenerPc' = "idle"
       /\ activeMsg' = 0
       /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                      deletedMsgs, crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\* Async JDA Requester completes POST /channels/{c}/messages (sendEmbed line 148).
AsyncSendCompletes ==
    \E req \in inFlight :
        /\ req.op = "send"
        /\ channel' = Append(channel, [id |-> nextEmbedId, kind |-> "bot_embed",
                                       author |-> req.author, fields |-> req.newFields])
        /\ nextEmbedId' = nextEmbedId + 1
        /\ inFlight' = inFlight \ {req}
        /\ UNCHANGED <<pendingEvents, nextMsgId, msgAuthor, msgConv, listenerPc, activeMsg,
                       deletedMsgs, crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\* Async JDA Requester completes PATCH /channels/{c}/messages/{id} (editEmbed line 188).
\* Overwrites the target embed with the full EmbedBuilder snapshot captured at queue time.
AsyncEditCompletes ==
    \E req \in inFlight :
        /\ req.op = "edit"
        /\ channel' = ReplaceEmbedFields(channel, req.targetId, req.newFields)
        /\ inFlight' = inFlight \ {req}
        /\ UNCHANGED <<pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                       listenerPc, activeMsg, deletedMsgs, crashedMsgs, droppedAsyncMsgs,
                       badEditAttempted>>

\* Async JDA Requester hits a Discord API error (5xx, 429, permissions);
\* onErrorMap(throwable -> null) (lines 139-147, 180-187) logs and swallows it.
AsyncRestActionFails ==
    /\ AllowAsyncFail
    /\ \E req \in inFlight :
        /\ inFlight' = inFlight \ {req}
        /\ droppedAsyncMsgs' = droppedAsyncMsgs \cup {req.msg}
        /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                       listenerPc, activeMsg, deletedMsgs, crashedMsgs, badEditAttempted>>

\* Valid quiescent end state (all bounded messages posted, handled, and settled).
Done ==
    /\ nextMsgId > MaxMsgs
    /\ Len(pendingEvents) = 0
    /\ listenerPc = "idle"
    /\ inFlight = {}
    /\ UNCHANGED vars

Next ==
    \/ UserPostsMessage
    \/ ListenerSkipsUnconverted
    \/ ListenerAcceptsConvertible
    \/ ListenerDeletesOriginal
    \/ ListenerCrashesOnEmptyChannel
    \/ ListenerQueuesEditEmbed
    \/ ListenerQueuesSendEmbed
    \/ AsyncSendCompletes
    \/ AsyncEditCompletes
    \/ AsyncRestActionFails
    \/ Done

Spec == Init /\ [][Next]_vars

-----------------------------------------------------------------------------
(* Invariants                                                              *)
-----------------------------------------------------------------------------

\* 1. The bot never deletes a user message that was not converted.
NoUnconvertedMessageDeleted ==
    \A m \in deletedMsgs : msgConv[m] = TRUE

\* 2. The bot never queues an embed edit targeting a non-bot or non-embed message.
NoForeignMessageEdited ==
    ~badEditAttempted

\* 3. A user's converted message is never appended onto another user's bot embed.
NoCrossAuthorEmbedMerge ==
    \A i \in 1..Len(channel) :
        channel[i].kind = "bot_embed" =>
            \A m \in channel[i].fields :
                (m = 0 => channel[i].author = "Alice")
                /\ (m > 0 => msgAuthor[m] = channel[i].author)

\* 4. Once the bot deletes a user message, editEmbed never crashes uncaught before queuing a reply.
NoCrashAfterDelete ==
    crashedMsgs = {}

\* 5. Even when Discord returns 200 OK for every request and no crash occurs,
\*    no deleted message is ever overwritten/lost by a stale async editMessage().queue().
NoLostUpdateOnHealthyDiscord ==
    (listenerPc = "idle" /\ inFlight = {} /\ crashedMsgs = {} /\ droppedAsyncMsgs = {}) =>
        \A m \in deletedMsgs :
            \E i \in 1..Len(channel) :
                channel[i].kind = "bot_embed" /\ m \in channel[i].fields

\* 6. No deleted message is silently dropped by onErrorMap when an async send/edit fails.
NoSilentDropOnAsyncError ==
    droppedAsyncMsgs = {}

=============================================================================
