---
name: verify-message-replacement
description: "Formally verify KorConverterBot's Discord message-replacement protocol in MessageListener (delete-then-edit/send, UnEditableMessageException guards, and async RestAction.queue() interleavings) using TLA+ and TLC. Use whenever modifying MessageListener.java, UnEditableMessageException.java, or BotAutoConfiguration.java, or changing how converted Discord messages are deleted, merged into embeds, or sent."
---

# Verify Message Replacement Protocol (TLA+ / TLC)

Formally checks the Discord message-replacement state machine in `MessageListener` across every bounded interleaving of JDA's Gateway event loop (`.complete()` synchronous REST calls) and JDA's asynchronous `RestAction.queue()` requester pool.

## Coverage Record & Sync Commit

- **Last confirmed sync commit:** `409e2c2546e58b666edd0f29954f08e1735368b1`
- **Covered files and functions:**
  - `korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/listener/MessageListener.java` — `onMessageReceived`, `isConvertableEvent`, `convertAndSend`, `sendEmbed`, `editEmbed`
  - `korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/entity/UnEditableMessageException.java` — `notEmbed`, `notMyBot`, `diffName`
  - `korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/configuration/BotAutoConfiguration.java` — `jda` (`JDABuilder.createDefault` sequential `InterfacedEventManager` assumption)

### Check whether a change touches verified code

Run this before deciding whether you need to re-verify or re-sync the model:

```bash
git diff 409e2c2546e58b666edd0f29954f08e1735368b1..HEAD -- \
  korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/listener/MessageListener.java \
  korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/entity/UnEditableMessageException.java \
  korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/configuration/BotAutoConfiguration.java
```

Also check unstaged/staged edits on those paths (`git diff -- <same paths>`). If any covered method changed, update `model/MessageReplacement.tla` first so the model stays true to the code, then run the check.

## Properties Verified

Every property below guards a concrete promise to Discord users:

| Invariant | Plain-sentence promise | User harm if broken | Status at `409e2c2` |
|---|---|---|---|
| `NoUnconvertedMessageDeleted` | The bot never deletes a user message that was not converted. | Normal Korean messages, URLs, or ignored messages are deleted from the channel. | **Passes** |
| `NoForeignMessageEdited` | The bot only ever queues embed edits against its own embed messages, never a user message or another bot's message. | Bot attempts an invalid Discord `PATCH` (HTTP 403) after already deleting the user's message, losing it. | **Passes** |
| `NoCrossAuthorEmbedMerge` | A user's converted message is never appended onto a different user's bot embed. | One user's text is displayed under another user's name and avatar. | **Passes** |
| `NoCrashAfterDelete` | Once the bot deletes a user's original message, `editEmbed` never crashes with an uncaught exception before queuing a replacement embed. | On the first convertible message in an empty channel, `history.retrievePast(5).complete().getFirst()` throws uncaught `NoSuchElementException` after `delete().complete()`, permanently deleting the message. | **Fails (known bug)** |
| `NoLostUpdateOnHealthyDiscord` | Even when every Discord HTTP request returns 200 OK and no crash occurs, no deleted message is ever overwritten by a stale async `editMessage().queue()`. | When a user sends two quick convertible messages after their bot embed, the second `retrievePast(5).complete()` reads the embed before the first async `PATCH` finishes and overwrites it, permanently erasing the first message. | **Fails (known bug)** |
| `NoSilentDropOnAsyncError` | No deleted message is silently discarded when an async `sendMessage().queue()` or `editMessage().queue()` fails. | `onErrorMap(throwable -> null)` swallows a Discord 5xx/429/permission error after `delete().complete()` already destroyed the original message, losing the message silently. | **Fails (known bug)** |

## Run the Check

Run the full model check (uses pinned `tla2tools.jar` v1.7.4 / TLC 2.19, verified by SHA-256, and writes temporary TLC state outside the repo):

```bash
.agents/skills/verify-message-replacement/scripts/check-model.sh
```

To check a single invariant in isolation (for example, after editing one guard or fixing one of the three known findings):

```bash
.agents/skills/verify-message-replacement/scripts/check-model.sh --invariant NoCrossAuthorEmbedMerge
.agents/skills/verify-message-replacement/scripts/check-model.sh --invariant NoLostUpdateOnHealthyDiscord
```

### Read every result with `/statechart`

Always inspect the model-check output using the **`/statechart`** skill against `.agents/skills/verify-message-replacement/model/MessageReplacement.tla` and `.agents/skills/verify-message-replacement/model/MessageReplacement.cfg`:

- When any invariant fails, `/statechart` reports each broken rule's shortest counterexample path in plain words (even when multiple invariants fail in one run).
- When all invariants pass (for example after fixing the three known findings or isolating a passing subset), `/statechart` draws a statechart of how the protocol moves between states.

## Code-to-Model Mapping

Every step treated as indivisible in `model/MessageReplacement.tla` corresponds to one indivisible step in `MessageListener.java`:

| Model symbol | Code location | What it models |
|---|---|---|
| `ListenerSkipsUnconverted` | `MessageListener.java:55-111` | `isConvertableEvent` returns `false` or `!result.converted()` returns before line 120. |
| `ListenerAcceptsConvertible` | `MessageListener.java:99-119` | `convertMessageUseCase.execute` returns `converted() == true`; listener prepares to delete. |
| `ListenerDeletesOriginal` | `MessageListener.java:120` | Synchronous `event.getMessage().delete().complete()`. Message is irreversibly removed from Discord. |
| `ListenerCrashesOnEmptyChannel` | `MessageListener.java:153-154, 122` | `history.retrievePast(5).complete().getFirst()` throws uncaught `NoSuchElementException` when channel is empty after deletion. |
| `HasEmbed`, `IsMyBot`, `MatchesAuthor` (`CanEditTop`) | `MessageListener.java:156-173`, `UnEditableMessageException.java:20-35` | Guard checks for `notEmbed`, `notMyBot`, and `diffName`. |
| `ListenerQueuesEditEmbed` | `MessageListener.java:175-188` | Captures full `new EmbedBuilder(existEmbed).addField(...)` snapshot and queues async `editMessage(data).onErrorMap(...).queue()`. |
| `ListenerQueuesSendEmbed` | `MessageListener.java:122-149` | Catches `UnEditableMessageException` and queues async `sendMessage(data).onErrorMap(...).queue()`. |
| `AsyncSendCompletes` | `MessageListener.java:137-148` | JDA Requester completes async `POST /channels/{c}/messages` with HTTP 200. |
| `AsyncEditCompletes` | `MessageListener.java:179-188` | JDA Requester completes async `PATCH /channels/{c}/messages/{id}` with HTTP 200, replacing the embed with the queued snapshot. |
| `AsyncRestActionFails` | `MessageListener.java:139-147, 180-187` | JDA Requester receives a Discord error and `onErrorMap(throwable -> null)` swallows it. |

## Telling a Real Bug from a Modeling Error

Never assume a counterexample is a modeling mistake, and never weaken an invariant to make TLC pass.

1. Read the shortest counterexample path from `/statechart` (each numbered step names the exact TLA+ action).
2. Translate each step to its Java call using the Code-to-Model Mapping table above.
3. Replay the exact sequence against the real `MessageListener` class (in a JUnit test under `korConverter/hexagonal/adapter/adapter-bot/src/test/java/org/specter/converter/adapter/bot/listener/` using an in-memory channel list and a deferred queue for `.queue()`, or live via `.agents/skills/verify`).
4. **If the real `MessageListener` reproduces the bad outcome:** it is a **real bug**. Report it in the code's words with the shortest step sequence, and do not modify the property to hide it.
5. **If the real `MessageListener` prevents the step:** it is a **modeling error** (or model drift after a code change). Update `model/MessageReplacement.tla` so its guards and atomicity match the real code, then re-run `check-model.sh` and `/statechart`.

## Updating the Verification After an Intended Code Change

When you intentionally change `MessageListener.java`, `UnEditableMessageException.java`, or `BotAutoConfiguration.java` (for example, to fix one of the known bugs or change embed-merging behavior):

1. Update `model/MessageReplacement.tla` so every action, guard, and sync/async boundary (`.complete()` vs `.queue()`, ordering of delete vs send/edit, exception handling) matches the updated Java code line-for-line.
   - Example: if `editEmbed` switches to `editMessage(data).complete()` and `sendEmbed` switches to `sendMessage(data).complete()`, make those actions execute synchronously while `listenerPc` waits instead of placing them in `inFlight`.
   - Example: if `editEmbed` handles an empty `retrievePast(5)` list by throwing `UnEditableMessageException`, remove `ListenerCrashesOnEmptyChannel` and route `Len(channel) = 0` to `ListenerQueuesSendEmbed` (or synchronous send).
2. Run `.agents/skills/verify-message-replacement/scripts/check-model.sh` and inspect the result with `/statechart`.
3. Update the **Status at `<commit>`** column in the Properties Verified table and the Code-to-Model Mapping line numbers if they changed.
4. **Only after** confirming that the model faithfully describes the committed code at the new revision, update `Last confirmed sync commit` in this `SKILL.md` and in the header comment of `model/MessageReplacement.tla`.

## Scope, Bounds, and Assumptions

- **Verified bounds:** `Authors = {"Alice", "Bob"}`, `MaxMsgs = 2` posted user messages per trace, 4 seed channel states (empty, prior user message, prior own bot embed for Alice, prior other-bot embed for Alice), `AllowAsyncFail = TRUE`, exploring 815 distinct states in under 1 second.
- **Single-thread event assumption:** Models `JDABuilder.createDefault(...)`'s default `InterfacedEventManager` (one `onMessageReceived` at a time) plus concurrent async `RestAction.queue()` workers. If `BotAutoConfiguration.jda` ever enables a concurrent `EventManager` or multi-instance consumer, the model must be extended to multiple listener workers.
- **Explicitly left out of this model:**
  - Discord's 25-field-per-embed limit (`EmbedBuilder.addField` throws uncaught `IllegalStateException` on the 26th field, also after `delete().complete()`).
  - `MessageListener.onMessageReceived` line 57 (`event.getGuild().getName()` throwing `IllegalStateException` on DM events before `ChannelType.PRIVATE` is checked).
  - `CheckIgnoreUserUseCase` vs `/ignore` cross-transaction TOCTOU (`isConvertableEvent` runs in a separate read-only transaction before `convertMessageUseCase`).
  - Failure of `event.getMessage().delete().complete()` itself (if deletion fails, the original message stays intact in Discord, so no post-delete loss occurs).
  - Two distinct Discord users sharing the exact same formatted `authorName` string (`"%s (%s)"`).
