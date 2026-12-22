# Message conversion

Message conversion watches guild text channels for messages typed in English QWERTY on a Korean two-set (두벌식) layout, deletes the original message, posts or appends a pink embed containing the original and converted Korean text, and records every evaluated message to the `message_log` audit table.

## Sub-features

- `convert-new-embed` deletes a convertible guild message and posts a new pink embed attributed to `<nickname> (<effectiveName>)`.
- `convert-append-embed` deletes a consecutive convertible message from the same author and appends a second field to the bot's existing embed instead of sending a new message.
- `convert-split-different-author` posts a separate embed when a different author sends a convertible message immediately after the first author.
- `convert-skip-nonconvertible` leaves already-Korean text, URLs (`http://`/`https://`), angle-bracketed tokens (`<...>`), and backtick-delimited code (`` `...` ``) untouched while still inserting a `message_log` row with `is_converted = false`.
- `convert-skip-bot` ignores messages authored by bots without deleting, converting, or writing a `message_log` row.
- `convert-skip-dm` does not convert messages sent in private DM channels.

## How to get to it (user POV)

- Send a QWERTY-typed Korean text message (for example `dkssudgktpdy`) in any guild text channel the bot can read and manage.
- Send a second QWERTY-typed message consecutively in the same channel as the same user to append to the existing embed.
- Send a non-convertible message (Korean text, URL, `<mention>`, or backtick code) in a guild text channel.
- Send a message as a bot account or in a private DM channel.

## Driving it with control-kor-bot

Preconditions:

- `control-kor-bot doctor --run-id "$KOR_VERIFY_RUN_ID"` reports `"healthy": true`.
- `control-kor-bot reset --run-id "$KOR_VERIFY_RUN_ID"` has restored `#general` (`200000000000000001`) to its single non-embed welcome message and truncated `ignore_user` and `message_log`.

- **Convert first message into a new embed.** Send `dkssudgktpdy` as `alice` (`AliceNick`) in `#general`. Run `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel general --content "dkssudgktpdy" --save-evidence message-conversion/01-first-convert.json`. `discord.original_deleted` is `true`, `discord.new_embed_messages` has 1 message with embed color `16767204` (`#FFD8E4`), author name `"AliceNick (Alice)"`, and field `{"name": "dkssudgktpdy", "value": "안녕하세요"}`; `db_message_log_recent` contains a row with `message = "dkssudgktpdy"`, `is_converted = true`, `converted_message = "안녕하세요"`.
- **Append consecutive message from same author.** Send `gkgk` as the same user in `#general`. Run `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel general --content "gkgk" --save-evidence message-conversion/02-append-embed.json`. `discord.original_deleted` is `true`, `discord.new_embed_messages` is empty, and `discord.edited_embed_messages` has 1 message whose embed now contains two fields in order: `dkssudgktpdy` → `안녕하세요` and `gkgk` → `하하`.
- **Split embed for a different author.** Send `rkskek` as a second user `bob` in `#general`. Run `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel general --user-id 300000000000000002 --username bob --global-name Bob --nickname BobNick --content "rkskek" --save-evidence message-conversion/03-other-author.json`. `discord.original_deleted` is `true`, `discord.edited_embed_messages` is empty, and `discord.new_embed_messages` has 1 new embed authored by `"BobNick (Bob)"` with field `rkskek` → `가나다`.
- **Skip non-convertible messages (Korean, URL, angle brackets, backticks).** Send `https://example.com` in `#general`. Run `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel general --content "https://example.com" --save-evidence message-conversion/04-skip-url.json`. `discord.original_deleted` is `false`, `discord.new_embed_messages` and `discord.edited_embed_messages` are empty, and `db_message_log_recent[0]` has `message = "https://example.com"`, `is_converted = false`, `converted_message = ""`. Repeat with `` "`dkssud`" `` or `"안녕하세요"` to confirm the same skip + audit-log behavior.
- **Skip bot-authored messages.** Send `dkssud` with `--bot`. Run `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel general --user-id 300000000000000088 --username helperbot --global-name HelperBot --nickname HelperBot --bot --content "dkssud" --save-evidence message-conversion/05-skip-bot.json`. `discord.original_deleted` is `false`, no REST calls are issued, and no new row is added to `message_log`.
- **Read-only proof of channel and DB state.** Run `.agents/skills/verify/scripts/control-kor-bot channel-state --run-id "$KOR_VERIFY_RUN_ID" --channel general --save-evidence message-conversion/06-channel-state.json` and `.agents/skills/verify/scripts/control-kor-bot db-query --run-id "$KOR_VERIFY_RUN_ID" --table message_log --save-evidence message-conversion/07-db-message-log.json`. Both artifacts confirm the two bot embeds, the untouched URL/bot messages, and the exact audit rows in PostgreSQL.

## Gotchas

- **Empty channel trap:** After deleting the user's message, the bot retrieves the last 5 messages from channel history and calls `.getFirst()` to decide whether to edit a prior embed. In a completely empty channel (zero prior messages), `.getFirst()` throws `NoSuchElementException` instead of falling back to sending a new embed. Keep the baseline welcome seed message (`control-kor-bot reset` without `--empty-channels`) unless specifically reproducing that edge case.
- **DM (`ChannelType.PRIVATE`) logging trap:** `onMessageReceived` logs `event.getGuild().getName()` before checking `event.isFromType(ChannelType.PRIVATE)`. On a real private/DM event where no guild exists, JDA throws `IllegalStateException` before the private-channel guard runs, so DM messages do not trigger conversion or DB writes, and the exception appears in `bot.log`.
- **Audit logging on non-convertible messages:** Non-convertible guild messages (Korean text, URLs, `<...>`, backticks) still write a `message_log` row with `is_converted = false` and `converted_message = ""`. Bot messages and ignored-user messages are filtered out before conversion and do NOT write a `message_log` row.
- **Default avatar fallback:** When the simulated user has no custom avatar hash (`avatar = null`), JDA populates the embed author icon with Discord's default embed avatar URL.
