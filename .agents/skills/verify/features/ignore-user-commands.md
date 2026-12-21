# Ignore user commands

Ignore user commands (`/ignore` and `/unignore`) let a Discord user opt out of automatic 영타→한글 conversion per channel and later opt back in, persisting the opt-out record in PostgreSQL (`ignore_user`).

## Sub-features

- `ignore-add` registers the invoking user in the current channel and replies publicly with `<name>님의 메시지가 무시됩니다.`.
- `ignore-duplicate` rejects a second `/ignore` in the same channel with an ephemeral reply `이미 무시 목록에 등록되어 있습니다.`.
- `ignore-suppresses-conversion` prevents message conversion and `message_log` recording for that user in the ignored channel while leaving other channels unaffected.
- `ignore-remove` deletes the user's opt-out record for the current channel, replies publicly with `<name>님의 메시지 무시가 취소되었습니다.`, and re-enables message conversion.
- `ignore-remove-missing` rejects `/unignore` when the user is not ignored in that channel with an ephemeral reply `무시 목록에 등록되어 있지 않습니다.`.
- `ignore-name-fallback` uses the user's Discord effective name when no guild member nickname is present.

## How to get to it (user POV)

- Run `/ignore` in a Discord channel to stop the bot from converting your messages in that channel.
- Send a QWERTY-typed Korean message in the ignored channel (and optionally a different channel) to observe suppression vs channel scoping.
- Run `/unignore` in the same channel to resume automatic message conversion.

## Driving it with control-kor-bot

Preconditions:

- `control-kor-bot doctor --run-id "$KOR_VERIFY_RUN_ID"` reports `"healthy": true`.
- `control-kor-bot reset --run-id "$KOR_VERIFY_RUN_ID"` has cleared `ignore_user`, `message_log`, and channel history to baseline.

- **Register ignore in `#general`.** Invoke `/ignore` as `alice` (`AliceNick`). Run `.agents/skills/verify/scripts/control-kor-bot slash --run-id "$KOR_VERIFY_RUN_ID" --command ignore --channel general --save-evidence ignore-user-commands/01-ignore-add.json`. `discord.reply.content` is `"AliceNick님의 메시지가 무시됩니다."`, `discord.reply.ephemeral` is `false`, and `db_ignore_user` contains 1 row for `(user_id=300000000000000001, channel_id=200000000000000001, name="AliceNick", version=0)`.
- **Reject duplicate `/ignore`.** Invoke `/ignore` again in `#general` as the same user. Run `.agents/skills/verify/scripts/control-kor-bot slash --run-id "$KOR_VERIFY_RUN_ID" --command ignore --channel general --save-evidence ignore-user-commands/02-ignore-duplicate.json`. `discord.reply.content` is `"이미 무시 목록에 등록되어 있습니다."`, `discord.reply.ephemeral` is `true`, and `db_ignore_user` still has only 1 row.
- **Confirm conversion is suppressed in `#general` only.** Send `dkssud` in `#general` and in `#secondary`:
  - Run `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel general --content "dkssud" --save-evidence ignore-user-commands/03-ignored-general.json`. `discord.original_deleted` is `false`, no embed is sent, and `message_log` remains empty.
  - Run `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel secondary --content "dkssud" --save-evidence ignore-user-commands/04-active-secondary.json`. `discord.original_deleted` is `true` and a new embed with `dkssud` → `안녕` is posted in `#secondary`, proving ignore is scoped per `(user_id, channel_id)`.
- **Remove ignore with `/unignore`.** Invoke `/unignore` in `#general`. Run `.agents/skills/verify/scripts/control-kor-bot slash --run-id "$KOR_VERIFY_RUN_ID" --command unignore --channel general --save-evidence ignore-user-commands/05-unignore.json`. `discord.reply.content` is `"AliceNick님의 메시지 무시가 취소되었습니다."`, `discord.reply.ephemeral` is `false`, and `db_ignore_user` is empty (`[]`).
- **Confirm conversion resumes in `#general`.** Send `dkssud` in `#general`. Run `.agents/skills/verify/scripts/control-kor-bot send-message --run-id "$KOR_VERIFY_RUN_ID" --channel general --content "dkssud" --save-evidence ignore-user-commands/06-resumed-general.json`. `discord.original_deleted` is `true` and a new embed with `dkssud` → `안녕` is posted.
- **Reject `/unignore` when not registered.** Invoke `/unignore` again in `#general`. Run `.agents/skills/verify/scripts/control-kor-bot slash --run-id "$KOR_VERIFY_RUN_ID" --command unignore --channel general --save-evidence ignore-user-commands/07-unignore-missing.json`. `discord.reply.content` is `"무시 목록에 등록되어 있지 않습니다."` and `discord.reply.ephemeral` is `true`.
- **Verify user-name fallback without guild member.** Invoke `/ignore` with `--no-guild --channel dm`. Run `.agents/skills/verify/scripts/control-kor-bot slash --run-id "$KOR_VERIFY_RUN_ID" --command ignore --channel dm --no-guild --save-evidence ignore-user-commands/08-name-fallback.json`. `discord.reply.content` is `"Alice님의 메시지가 무시됩니다."` and `db_ignore_user` records `name = "Alice"`.
- **Read-only DB proof.** Run `.agents/skills/verify/scripts/control-kor-bot db-query --run-id "$KOR_VERIFY_RUN_ID" --table ignore_user --save-evidence ignore-user-commands/09-db-ignore-user.json` to confirm final persisted rows.

## Gotchas

- Ignore state is keyed by `(user_id, channel_id)`, not globally per guild. Always verify the channel ID when asserting suppression.
- Ephemeral replies set Discord interaction callback flag `64` (`discord.reply.ephemeral: true`). Public replies omit it (`ephemeral: false`).
- `AddIgnoreUserUseCase` rejects blank names; when passing `--no-nickname` in a guild, JDA falls back to the user's `global_name` (or `username` if `global_name` is null).
- Because `/ignore` catches `RuntimeException` and returns `"이미 무시 목록에 등록되어 있습니다."`, verify the `ignore_user` DB table to confirm the failure was truly a duplicate and not an unexpected DB error.
