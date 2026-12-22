------------------------- MODULE MessageReplacement -------------------------
(***************************************************************************)
(* Formal model of KorConverterBot's Discord message-replacement protocol. *)
(*                                                                         *)
(* Covered code (sync commit 51d701b1ec07c6d0c7f1506d1f115ddea31bd673):    *)
(*   - korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/       *)
(*     specter/converter/adapter/bot/listener/MessageListener.java         *)
(*       * onMessageReceived (lines 52-67)                                 *)
(*       * isConvertableEvent (lines 69-95)                                *)
(*       * convertAndSend (lines 97-135)                                   *)
(*       * deleteOriginal (lines 137-147)                                  *)
(*       * sendEmbed (lines 149-159)                                       *)
(*       * editEmbed (lines 161-194)                                       *)
(*   - .../entity/UnEditableMessageException.java                          *)
(*       * diffName, notEmbed, notMyBot, noPastMessage                     *)
(*   - .../configuration/BotAutoConfiguration.java                         *)
(*       * jda() (lines 72-95: JDABuilder.createDefault uses single-thread *)
(*         InterfacedEventManager; all REST calls run via .complete())     *)
(*                                                                         *)
(* Atomicity mapping:                                                      *)
(*   - Single JDA Gateway event thread runs onMessageReceived one event    *)
(*     at a time.                                                          *)
(*   - Synchronous Discord REST calls (.complete()) in replace-then-delete *)
(*     order:                                                              *)
(*       1) history.retrievePast(5).complete()      [lines 165-168]        *)
(*       2a) message.editMessage(data).complete()   [line 193]             *)
(*       2b) channel.sendMessage(data).complete()   [line 158]             *)
(*       3) event.getMessage().delete().complete()  [line 139]             *)
(*   - Any REST failure in (1), (2a), or (2b) is caught at lines 124-132   *)
(*     and returns before (3) deleteOriginal runs, leaving the user's      *)
(*     original message intact.                                            *)
(***************************************************************************)

EXTENDS Naturals, Sequences, FiniteSets, TLC

CONSTANTS
    Authors,        \* Distinct Discord authors, e.g. {"Alice", "Bob"}
    MaxMsgs,        \* Maximum user messages posted per trace, e.g. 2
    AllowAsyncFail  \* TRUE to model Discord API errors on any REST call

VARIABLES
    channel,          \* Sequence of Discord messages in channel (oldest -> newest)
    pendingEvents,    \* FIFO queue of MESSAGE_CREATE msg ids awaiting onMessageReceived
    nextMsgId,        \* Next user message id to allocate (1..MaxMsgs)
    nextEmbedId,      \* Next bot embed id to allocate (101..)
    msgAuthor,        \* Function: msgId -> author (for posted user messages)
    msgConv,          \* Function: msgId -> BOOLEAN (ConvertMessageResult.converted())
    listenerPc,       \* "idle" | "retrieve_past" | "edit_embed" | "send_embed" | "delete_orig"
    activeMsg,        \* Current msgId being processed by MessageListener (0 if idle)
    editTarget,       \* Embed message id selected by retrievePast for edit_embed (0 otherwise)
    editFields,       \* Embed field snapshot captured at retrievePast for edit_embed ({} otherwise)
    inFlight,         \* Set of async RestAction.queue() requests (empty in sync protocol)
    deletedMsgs,      \* Set of user msgIds deleted at MessageListener.java:139
    crashedMsgs,      \* Set of user msgIds lost to an uncaught exception after deletion
    droppedAsyncMsgs, \* Set of deleted user msgIds whose replacement REST call failed
    badEditAttempted  \* TRUE if editEmbed ever targets a non-bot_embed message

vars == <<
    channel, pendingEvents, nextMsgId, nextEmbedId,
    msgAuthor, msgConv, listenerPc, activeMsg, editTarget, editFields,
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

\* Mirrors MessageListener.editEmbed guards (lines 170-187):
\*   - !message.getEmbeds().isEmpty()     (line 173 -> notEmbed)
\*   - isMyBot                            (lines 170-171, 177 -> notMyBot)
\*   - existEmbed.getAuthor().getName().equals(authorName) (lines 182-187 -> diffName)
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
    /\ editTarget = 0
    /\ editFields = {}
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
       /\ UNCHANGED <<nextEmbedId, listenerPc, activeMsg, editTarget, editFields,
                      inFlight, deletedMsgs, crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\* MessageListener.onMessageReceived (lines 52-67) + isConvertableEvent (lines 69-95)
\* + convertAndSend (lines 97-109):
\*   Case A: !result.converted() (or skipped by isConvertableEvent) -> returns without deleting.
ListenerSkipsUnconverted ==
    /\ listenerPc = "idle"
    /\ Len(pendingEvents) > 0
    /\ LET mid == Head(pendingEvents) IN
       /\ msgConv[mid] = FALSE
       /\ pendingEvents' = Tail(pendingEvents)
       /\ UNCHANGED <<channel, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                      listenerPc, activeMsg, editTarget, editFields, inFlight,
                      deletedMsgs, crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\*   Case B: result.converted() == TRUE -> enters editEmbed (line 119) before any delete.
ListenerAcceptsConvertible ==
    /\ listenerPc = "idle"
    /\ Len(pendingEvents) > 0
    /\ LET mid == Head(pendingEvents) IN
       /\ msgConv[mid] = TRUE
       /\ pendingEvents' = Tail(pendingEvents)
       /\ listenerPc' = "retrieve_past"
       /\ activeMsg' = mid
       /\ UNCHANGED <<channel, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                      editTarget, editFields, inFlight, deletedMsgs, crashedMsgs,
                      droppedAsyncMsgs, badEditAttempted>>

\* MessageListener.editEmbed lines 163-191:
\*   history.retrievePast(5).complete() filters out activeMsg (incomingMessageId).
\*   Top remaining message passes CanEditTop(top, author); captures EmbedBuilder
\*   snapshot and prepares synchronous message.editMessage(data).complete().
ListenerRetrievePastSelectsEdit ==
    /\ listenerPc = "retrieve_past"
    /\ LET past == RemoveById(channel, activeMsg) IN
       /\ Len(past) > 0
       /\ LET top == past[Len(past)]
              mid == activeMsg
              author == msgAuthor[mid]
          IN
          /\ CanEditTop(top, author)
          /\ editTarget' = top.id
          /\ editFields' = top.fields \cup {mid}
          /\ badEditAttempted' = (badEditAttempted \/ (top.kind # "bot_embed"))
          /\ listenerPc' = "edit_embed"
          /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                         activeMsg, inFlight, deletedMsgs, crashedMsgs, droppedAsyncMsgs>>

\* MessageListener.editEmbed lines 163-187 -> catch (UnEditableMessageException) lines 120-123:
\*   Either no past message exists after filtering out activeMsg (noPastMessage)
\*   or top remaining message fails CanEditTop (notEmbed / notMyBot / diffName).
\*   Transitions to sendEmbed fallback.
ListenerRetrievePastFallsBackToSend ==
    /\ listenerPc = "retrieve_past"
    /\ LET past == RemoveById(channel, activeMsg)
           author == msgAuthor[activeMsg]
       IN
       /\ IF Len(past) = 0 THEN TRUE ELSE ~CanEditTop(past[Len(past)], author)
       /\ listenerPc' = "send_embed"
       /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                      activeMsg, editTarget, editFields, inFlight, deletedMsgs,
                      crashedMsgs, droppedAsyncMsgs, badEditAttempted>>

\* Discord REST error on history.retrievePast(5).complete() (line 165):
\*   Caught by convertAndSend catch (RuntimeException) (lines 124-132), returns
\*   without calling deleteOriginal.
ListenerRetrievePastFails ==
    /\ AllowAsyncFail
    /\ listenerPc = "retrieve_past"
    /\ droppedAsyncMsgs' = IF activeMsg \in deletedMsgs
                           THEN droppedAsyncMsgs \cup {activeMsg}
                           ELSE droppedAsyncMsgs
    /\ listenerPc' = "idle"
    /\ activeMsg' = 0
    /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                   editTarget, editFields, inFlight, deletedMsgs, crashedMsgs,
                   badEditAttempted>>

\* MessageListener.editEmbed line 193:
\*   Synchronous message.editMessage(data).complete() succeeds with HTTP 200,
\*   then convertAndSend advances to deleteOriginal (line 134).
ListenerEditEmbedCompletes ==
    /\ listenerPc = "edit_embed"
    /\ channel' = ReplaceEmbedFields(channel, editTarget, editFields)
    /\ editTarget' = 0
    /\ editFields' = {}
    /\ listenerPc' = "delete_orig"
    /\ UNCHANGED <<pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                   activeMsg, inFlight, deletedMsgs, crashedMsgs, droppedAsyncMsgs,
                   badEditAttempted>>

\* Discord REST error on message.editMessage(data).complete() (line 193):
\*   Caught by convertAndSend catch (RuntimeException) (lines 124-132), returns
\*   without calling deleteOriginal.
ListenerEditEmbedFails ==
    /\ AllowAsyncFail
    /\ listenerPc = "edit_embed"
    /\ droppedAsyncMsgs' = IF activeMsg \in deletedMsgs
                           THEN droppedAsyncMsgs \cup {activeMsg}
                           ELSE droppedAsyncMsgs
    /\ editTarget' = 0
    /\ editFields' = {}
    /\ listenerPc' = "idle"
    /\ activeMsg' = 0
    /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                   inFlight, deletedMsgs, crashedMsgs, badEditAttempted>>

\* MessageListener.sendEmbed line 158:
\*   Synchronous channel.sendMessage(data).complete() succeeds with HTTP 200,
\*   then convertAndSend advances to deleteOriginal (line 134).
ListenerSendEmbedCompletes ==
    /\ listenerPc = "send_embed"
    /\ channel' = Append(channel, [id |-> nextEmbedId, kind |-> "bot_embed",
                                   author |-> msgAuthor[activeMsg], fields |-> {activeMsg}])
    /\ nextEmbedId' = nextEmbedId + 1
    /\ listenerPc' = "delete_orig"
    /\ UNCHANGED <<pendingEvents, nextMsgId, msgAuthor, msgConv, activeMsg,
                   editTarget, editFields, inFlight, deletedMsgs, crashedMsgs,
                   droppedAsyncMsgs, badEditAttempted>>

\* Discord REST error on channel.sendMessage(data).complete() (line 158):
\*   Caught by convertAndSend catch (RuntimeException) (lines 124-132), returns
\*   without calling deleteOriginal.
ListenerSendEmbedFails ==
    /\ AllowAsyncFail
    /\ listenerPc = "send_embed"
    /\ droppedAsyncMsgs' = IF activeMsg \in deletedMsgs
                           THEN droppedAsyncMsgs \cup {activeMsg}
                           ELSE droppedAsyncMsgs
    /\ listenerPc' = "idle"
    /\ activeMsg' = 0
    /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                   editTarget, editFields, inFlight, deletedMsgs, crashedMsgs,
                   badEditAttempted>>

\* MessageListener.deleteOriginal line 139:
\*   Synchronous event.getMessage().delete().complete() succeeds after replacement.
ListenerDeleteOriginalCompletes ==
    /\ listenerPc = "delete_orig"
    /\ channel' = RemoveById(channel, activeMsg)
    /\ deletedMsgs' = deletedMsgs \cup {activeMsg}
    /\ listenerPc' = "idle"
    /\ activeMsg' = 0
    /\ UNCHANGED <<pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                   editTarget, editFields, inFlight, crashedMsgs, droppedAsyncMsgs,
                   badEditAttempted>>

\* Discord REST error on event.getMessage().delete().complete() (lines 139-146):
\*   Logged and swallowed; replacement embed is already published and original message stays.
ListenerDeleteOriginalFails ==
    /\ AllowAsyncFail
    /\ listenerPc = "delete_orig"
    /\ listenerPc' = "idle"
    /\ activeMsg' = 0
    /\ UNCHANGED <<channel, pendingEvents, nextMsgId, nextEmbedId, msgAuthor, msgConv,
                   editTarget, editFields, inFlight, deletedMsgs, crashedMsgs,
                   droppedAsyncMsgs, badEditAttempted>>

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
    \/ ListenerRetrievePastSelectsEdit
    \/ ListenerRetrievePastFallsBackToSend
    \/ ListenerRetrievePastFails
    \/ ListenerEditEmbedCompletes
    \/ ListenerEditEmbedFails
    \/ ListenerSendEmbedCompletes
    \/ ListenerSendEmbedFails
    \/ ListenerDeleteOriginalCompletes
    \/ ListenerDeleteOriginalFails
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
