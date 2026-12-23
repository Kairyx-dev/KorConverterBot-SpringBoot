---
name: verify-message-replacement
description: "Formally verify KorConverterBot's Discord message-replacement protocol in MessageListener (synchronous replace-then-delete, UnEditableMessageException guards, and REST failure paths) using TLA+ and TLC. Use whenever modifying MessageListener.java, UnEditableMessageException.java, or BotAutoConfiguration.java, or changing how converted Discord messages are deleted, merged into embeds, or sent."
---

# Verify Message Replacement Protocol (TLA+ / TLC)

Formally checks the Discord message-replacement state machine in `MessageListener` across every bounded interleaving of incoming Discord messages and JDA's Gateway event loop (`.complete()` synchronous REST calls and their failure paths).

## Coverage Record & Sync Commit

- **Last confirmed sync commit:** `51d701b1ec07c6d0c7f1506d1f115ddea31bd673`
- **Covered files and functions:**
  - `korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/listener/MessageListener.java` — `onMessageReceived`, `isConvertableEvent`, `convertAndSend`, `deleteOriginal`, `sendEmbed`, `editEmbed`
  - `korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/entity/UnEditableMessageException.java` — `diffName`, `notEmbed`, `notMyBot`, `noPastMessage`
  - `korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/configuration/BotAutoConfiguration.java` — `jda` (`JDABuilder.createDefault` sequential `InterfacedEventManager` assumption)

### Check whether a change touches verified code

Run this before deciding whether you need to re-verify or re-sync the model:

```bash
git diff 51d701b1ec07c6d0c7f1506d1f115ddea31bd673..HEAD -- \
  korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/listener/MessageListener.java \
  korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/entity/UnEditableMessageException.java \
  korConverter/hexagonal/adapter/adapter-bot/src/main/java/org/specter/converter/adapter/bot/configuration/BotAutoConfiguration.java
```

Also check unstaged/staged edits on those paths (`git diff -- <same paths>`). If any covered method changed, update `model/MessageReplacement.tla` first so the model stays true to the code, then run the check.

## Properties Verified

Every property below guards a concrete promise to Discord users:

| Invariant | Plain-sentence promise | User harm if broken | Status at `51d701b` |
|---|---|---|---|
| `NoUnconvertedMessageDeleted` | The bot never deletes a user message that was not converted. | Normal Korean messages, URLs, or ignored messages are deleted from the channel. | **Passes** |
| `NoForeignMessageEdited` | The bot only ever attempts embed edits against its own embed messages, never a user message or another bot's message. | Bot attempts an invalid Discord `PATCH` (HTTP 403) against another user's or bot's message. | **Passes** |
| `NoCrossAuthorEmbedMerge` | A user's converted message is never appended onto a different user's bot embed. | One user's text is displayed under another user's name and avatar. | **Passes** |
| `NoCrashAfterDelete` | Once the bot deletes a user's original message, `editEmbed` never crashes with an uncaught exception before publishing a replacement embed. | On the first convertible message in an empty channel, `retrievePast` throws uncaught `NoSuchElementException` after deleting the message, permanently losing it. | **Passes** |
| `NoLostUpdateOnHealthyDiscord` | Even when every Discord HTTP request returns 200 OK and no crash occurs, no deleted message is ever overwritten by a stale edit. | When a user sends two quick convertible messages after their bot embed, a stale edit overwrites the first update and permanently erases it. | **Passes** |
| `NoSilentDropOnAsyncError` | No deleted message is silently discarded when a `retrievePast`, `sendMessage`, or `editMessage` REST call fails. | A Discord 5xx/429/permission error destroys the user's message silently because deletion already ran before replacement succeeded. | **Passes** |

## Run the Check

Run the full model check (uses pinned `tla2tools.jar` v1.7.4 / TLC 2.19, verified by SHA-256, and writes temporary TLC state outside the repo):

```bash
.agents/skills/verify-message-replacement/scripts/check-model.sh
```

To check a single invariant in isolation (for example, after editing one guard):

```bash
.agents/skills/verify-message-replacement/scripts/check-model.sh --invariant NoCrossAuthorEmbedMerge
.agents/skills/verify-message-replacement/scripts/check-model.sh --invariant NoLostUpdateOnHealthyDiscord
```

### Read every result with `/statechart`

Always inspect the model-check output using the **`/statechart`** skill against `.agents/skills/verify-message-replacement/model/MessageReplacement.tla` and `.agents/skills/verify-message-replacement/model/MessageReplacement.cfg`:

- When any invariant fails, `/statechart` reports each broken rule's shortest counterexample path in plain words (even when multiple invariants fail in one run).
- When all invariants pass, `/statechart` draws a statechart of how the protocol moves between states.

## Code-to-Model Mapping

Every step treated as indivisible in `model/MessageReplacement.tla` corresponds to one indivisible step in `MessageListener.java`:

| Model symbol | Code location | What it models |
|---|---|---|
| `ListenerSkipsUnconverted` | `MessageListener.java:52-109` | `isConvertableEvent` returns `false` or `!result.converted()` returns before line 117. |
| `ListenerAcceptsConvertible` | `MessageListener.java:97-119` | `convertMessageUseCase.execute` returns `converted() == true`; listener enters `editEmbed` before any delete. |
| `HasEmbed`, `IsMyBot`, `MatchesAuthor` (`CanEditTop`) | `MessageListener.java:170-187`, `UnEditableMessageException.java:20-43` | Guard checks for `noPastMessage`, `notEmbed`, `notMyBot`, and `diffName`. |
| `ListenerRetrievePastSelectsEdit` | `MessageListener.java:163-191` | `history.retrievePast(5).complete()` filters out `incomingMessageId`; top remaining message passes `CanEditTop` and prepares `EmbedBuilder` snapshot. |
| `ListenerRetrievePastFallsBackToSend` | `MessageListener.java:163-187, 120-123` | Filtered history is empty (`noPastMessage`) or top message fails `CanEditTop`; caught `UnEditableMessageException` routes to `sendEmbed`. |
| `ListenerRetrievePastFails` | `MessageListener.java:165, 124-132` | Discord REST error on `history.retrievePast(5).complete()` is caught and logged; returns without calling `deleteOriginal`. |
| `ListenerEditEmbedCompletes` | `MessageListener.java:193, 134` | Synchronous `message.editMessage(data).complete()` succeeds with HTTP 200; advances to `deleteOriginal`. |
| `ListenerEditEmbedFails` | `MessageListener.java:193, 124-132` | Discord REST error on `message.editMessage(data).complete()` is caught and logged; returns without calling `deleteOriginal`. |
| `ListenerSendEmbedCompletes` | `MessageListener.java:158, 134` | Synchronous `channel.sendMessage(data).complete()` succeeds with HTTP 200; advances to `deleteOriginal`. |
| `ListenerSendEmbedFails` | `MessageListener.java:158, 124-132` | Discord REST error on `channel.sendMessage(data).complete()` is caught and logged; returns without calling `deleteOriginal`. |
| `ListenerDeleteOriginalCompletes` | `MessageListener.java:137-139` | Synchronous `event.getMessage().delete().complete()` removes the original message after replacement succeeded. |
| `ListenerDeleteOriginalFails` | `MessageListener.java:139-146` | Discord REST error on `delete().complete()` is caught and logged; replacement embed remains published and original message stays intact. |

## Telling a Real Bug from a Modeling Error

Never assume a counterexample is a modeling mistake, and never weaken an invariant to make TLC pass.

1. Read the shortest counterexample path from `/statechart` (each numbered step names the exact TLA+ action).
2. Translate each step to its Java call using the Code-to-Model Mapping table above.
3. Replay the exact sequence against the real `MessageListener` class (in a JUnit test under `korConverter/hexagonal/adapter/adapter-bot/src/test/java/org/specter/converter/adapter/bot/listener/` using `FakeDiscordChannel`, or live via `.agents/skills/verify`).
4. **If the real `MessageListener` reproduces the bad outcome:** it is a **real bug**. Report it in the code's words with the shortest step sequence, and do not modify the property to hide it.
5. **If the real `MessageListener` prevents the step:** it is a **modeling error** (or model drift after a code change). Update `model/MessageReplacement.tla` so its guards and atomicity match the real code, then re-run `check-model.sh` and `/statechart`.

## Updating the Verification After an Intended Code Change

When you intentionally change `MessageListener.java`, `UnEditableMessageException.java`, or `BotAutoConfiguration.java`:

1. Update `model/MessageReplacement.tla` so every action, guard, and sync/async boundary (`.complete()` vs `.queue()`, ordering of replace vs delete, exception handling) matches the updated Java code line-for-line.
2. Run `.agents/skills/verify-message-replacement/scripts/check-model.sh` and inspect the result with `/statechart`.
3. Update the **Status** column in the Properties Verified table and the Code-to-Model Mapping line numbers if they changed.
4. **Only after** confirming that the model faithfully describes the committed code at the new revision, update `Last confirmed sync commit` in this `SKILL.md` and in the header comment of `model/MessageReplacement.tla`.

## Scope, Bounds, and Assumptions

- **Verified bounds:** `Authors = {"Alice", "Bob"}`, `MaxMsgs = 2` posted user messages per trace, 4 seed channel states (empty, prior user message, prior own bot embed for Alice, prior other-bot embed for Alice), `AllowAsyncFail = TRUE` (modeling REST failures on `retrievePast`, `editMessage`, `sendMessage`, and `delete`), exploring 1,108 distinct states (1,824 generated, depth 11) in ~1 second.
- **Single-thread event assumption:** Models `JDABuilder.createDefault(...)`'s default `InterfacedEventManager` (one `onMessageReceived` at a time) with synchronous `.complete()` REST calls. If `BotAutoConfiguration.jda` ever enables a concurrent `EventManager` or multi-instance consumer, the model must be extended to multiple listener workers.
- **Explicitly left out of this model:**
  - Discord's 25-field / 6000-character embed limit (`EmbedBuilder.build()` throws `IllegalStateException`; under replace-then-delete this is caught before deletion so the original message stays intact).
  - `MessageListener.onMessageReceived` line 55 (`event.getGuild().getName()` throwing `IllegalStateException` on DM events before `ChannelType.PRIVATE` is checked).
  - `CheckIgnoreUserUseCase` vs `/ignore` cross-transaction TOCTOU (`isConvertableEvent` runs in a separate read-only transaction before `convertMessageUseCase`).
  - Two distinct Discord users sharing the exact same formatted `authorName` string (`"%s (%s)"`).
