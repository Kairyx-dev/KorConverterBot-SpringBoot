#!/usr/bin/env python3
"""Local Discord Gateway v10 + REST API v10 simulator for KorConverterBot verification.

Listens on two localhost TCP ports:
  1. --socks-port: SOCKS5 proxy that terminates TLS for discord.com (REST API v10)
     and gateway.discord.gg (Gateway v10 WebSocket) using a disposable self-signed cert.
  2. --control-port: Plain HTTP JSON control plane used by control-kor-bot to inspect
     readiness, inject MESSAGE_CREATE / INTERACTION_CREATE events, inspect simulated
     channel history and REST trace, and reset state between journeys.

Pure Python 3 standard library (no external dependencies).
"""

from __future__ import annotations

import argparse
import base64
import hashlib
import http.server
import json
import os
import select
import signal
import socket
import socketserver
import ssl
import struct
import sys
import threading
import time
import urllib.parse
import zlib
from datetime import datetime, timezone
from typing import Any


BOT_ID = "900000000000000001"
BOT_USERNAME = "KorConverterBot"
GUILD_ID = "100000000000000001"
GUILD_NAME = "Verify Guild"
GENERAL_CHANNEL_ID = "200000000000000001"
SECONDARY_CHANNEL_ID = "200000000000000002"
DM_CHANNEL_ID = "290000000000000001"
DEFAULT_USER_ID = "300000000000000001"
DEFAULT_USERNAME = "alice"
DEFAULT_GLOBAL_NAME = "Alice"
DEFAULT_NICKNAME = "AliceNick"
SEED_AUTHOR_ID = "300000000000000099"
WS_MAGIC = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"


def utc_now_iso() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%S.000000+00:00")


class SnowflakeGen:
    def __init__(self, start: int = 500000000000000001) -> None:
        self._lock = threading.Lock()
        self._val = start

    def next_id(self) -> str:
        with self._lock:
            self._val += 1
            return str(self._val)


class GatewaySession:
    """Manages a single JDA WebSocket Gateway v10 connection."""

    def __init__(self, conn: ssl.SSLSocket, use_zlib: bool) -> None:
        self.conn = conn
        self.use_zlib = use_zlib
        self.send_lock = threading.Lock()
        self.compressor = zlib.compressobj() if use_zlib else None
        self.seq = 0
        self.closed = False

    def send_json(self, payload: dict[str, Any]) -> None:
        raw = json.dumps(payload, separators=(",", ":")).encode("utf-8")
        with self.send_lock:
            if self.closed:
                raise ConnectionError("Gateway session closed")
            if self.compressor is not None:
                data = self.compressor.compress(raw) + self.compressor.flush(zlib.Z_SYNC_FLUSH)
                self._write_frame(0x2, data)
            else:
                self._write_frame(0x1, raw)

    def send_dispatch(self, event_name: str, data: dict[str, Any]) -> int:
        with self.send_lock:
            self.seq += 1
            seq = self.seq
        self.send_json({"op": 0, "s": seq, "t": event_name, "d": data})
        return seq

    def send_pong(self, payload: bytes) -> None:
        with self.send_lock:
            if not self.closed:
                self._write_frame(0xA, payload)

    def send_close(self, code: int = 1000, reason: str = "") -> None:
        body = struct.pack("!H", code) + reason.encode("utf-8")
        with self.send_lock:
            if not self.closed:
                try:
                    self._write_frame(0x8, body)
                except OSError:
                    pass
                self.closed = True

    def _write_frame(self, opcode: int, data: bytes) -> None:
        header = bytearray([0x80 | (opcode & 0x0F)])
        length = len(data)
        if length < 126:
            header.append(length)
        elif length < 65536:
            header.append(126)
            header.extend(struct.pack("!H", length))
        else:
            header.append(127)
            header.extend(struct.pack("!Q", length))
        self.conn.sendall(bytes(header) + data)


class DiscordState:
    def __init__(self, expected_token: str) -> None:
        self.expected_token = expected_token
        self.lock = threading.RLock()
        self.cond = threading.Condition(self.lock)
        self.snowflakes = SnowflakeGen()

        self.gateway_session: GatewaySession | None = None
        self.gateway_ready = False
        self.gateway_intents: int | None = None
        self.presence_status: str | None = None
        self.registered_commands: list[dict[str, Any]] = []

        self.channels: dict[str, list[dict[str, Any]]] = {}
        self.rest_log: list[dict[str, Any]] = []
        self.interaction_replies: dict[str, dict[str, Any]] = {}
        self._seed_baseline_channels()

    def _seed_baseline_channels(self) -> None:
        self.channels = {
            GENERAL_CHANNEL_ID: [self._make_seed_message(GENERAL_CHANNEL_ID, "Welcome to #general")],
            SECONDARY_CHANNEL_ID: [self._make_seed_message(SECONDARY_CHANNEL_ID, "Welcome to #secondary")],
            DM_CHANNEL_ID: [],
        }

    def _make_seed_message(self, channel_id: str, content: str) -> dict[str, Any]:
        return {
            "id": self.snowflakes.next_id(),
            "channel_id": channel_id,
            "guild_id": GUILD_ID,
            "author": {
                "id": SEED_AUTHOR_ID,
                "username": "system_seed",
                "discriminator": "0",
                "global_name": "System Seed",
                "avatar": None,
                "bot": False,
            },
            "content": content,
            "timestamp": utc_now_iso(),
            "edited_timestamp": None,
            "tts": False,
            "mention_everyone": False,
            "mentions": [],
            "mention_roles": [],
            "attachments": [],
            "embeds": [],
            "pinned": False,
            "type": 0,
        }

    def reset(self, empty_channels: bool = False) -> None:
        with self.cond:
            self.rest_log.clear()
            self.interaction_replies.clear()
            if empty_channels:
                self.channels = {
                    GENERAL_CHANNEL_ID: [],
                    SECONDARY_CHANNEL_ID: [],
                    DM_CHANNEL_ID: [],
                }
            else:
                self._seed_baseline_channels()
            self.cond.notify_all()

    def record_rest(
        self, method: str, path: str, status: int, req_body: Any, resp_body: Any
    ) -> None:
        with self.cond:
            self.rest_log.append(
                {
                    "timestamp": utc_now_iso(),
                    "method": method,
                    "path": path,
                    "status": status,
                    "request": req_body,
                    "response": resp_body,
                }
            )
            self.cond.notify_all()

    def status_snapshot(self) -> dict[str, Any]:
        with self.lock:
            return {
                "gateway_connected": self.gateway_session is not None and not self.gateway_session.closed,
                "gateway_ready": self.gateway_ready,
                "gateway_intents": self.gateway_intents,
                "presence_status": self.presence_status,
                "bot_id": BOT_ID,
                "guild_id": GUILD_ID,
                "channels": {
                    "general": GENERAL_CHANNEL_ID,
                    "secondary": SECONDARY_CHANNEL_ID,
                    "dm": DM_CHANNEL_ID,
                },
                "registered_commands": [c.get("name") for c in self.registered_commands],
                "registered_command_details": list(self.registered_commands),
                "rest_call_count": len(self.rest_log),
            }


def read_exact(sock: socket.socket, n: int) -> bytes:
    buf = bytearray()
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise EOFError("Unexpected EOF")
        buf.extend(chunk)
    return bytes(buf)


def read_http_request(sock: socket.socket) -> tuple[str, str, dict[str, str], bytes] | None:
    buf = bytearray()
    while b"\r\n\r\n" not in buf:
        chunk = sock.recv(4096)
        if not chunk:
            if not buf:
                return None
            raise EOFError("Truncated HTTP headers")
        buf.extend(chunk)
    sep = buf.index(b"\r\n\r\n")
    head = bytes(buf[:sep]).decode("iso-8859-1")
    rest = bytearray(buf[sep + 4 :])
    lines = head.split("\r\n")
    parts = lines[0].split(" ")
    if len(parts) < 2:
        raise ValueError(f"Malformed HTTP request line: {lines[0]!r}")
    method, target = parts[0], parts[1]
    headers: dict[str, str] = {}
    for line in lines[1:]:
        if ":" in line:
            k, v = line.split(":", 1)
            headers[k.strip().lower()] = v.strip()

    if headers.get("transfer-encoding", "").lower() == "chunked":
        body = _read_chunked_body(sock, rest)
    else:
        content_length = int(headers.get("content-length", "0"))
        while len(rest) < content_length:
            chunk = sock.recv(content_length - len(rest))
            if not chunk:
                raise EOFError("Truncated HTTP body")
            rest.extend(chunk)
        body = bytes(rest[:content_length])
    return method, target, headers, body


def _read_chunked_body(sock: socket.socket, initial: bytearray) -> bytes:
    buf = initial
    out = bytearray()
    while True:
        while b"\r\n" not in buf:
            chunk = sock.recv(4096)
            if not chunk:
                raise EOFError("Truncated chunk header")
            buf.extend(chunk)
        idx = buf.index(b"\r\n")
        size = int(bytes(buf[:idx]).split(b";", 1)[0].strip(), 16)
        del buf[: idx + 2]
        if size == 0:
            while len(buf) < 2:
                chunk = sock.recv(4096)
                if not chunk:
                    break
                buf.extend(chunk)
            return bytes(out)
        while len(buf) < size + 2:
            chunk = sock.recv(4096)
            if not chunk:
                raise EOFError("Truncated chunk payload")
            buf.extend(chunk)
        out.extend(buf[:size])
        del buf[: size + 2]


def write_http_response(
    sock: socket.socket,
    status: int,
    reason: str,
    body: bytes = b"",
    content_type: str = "application/json",
    extra_headers: dict[str, str] | None = None,
) -> None:
    hdrs = [
        f"HTTP/1.1 {status} {reason}",
        f"Content-Length: {len(body)}",
        "Connection: keep-alive",
        "X-RateLimit-Limit: 50",
        "X-RateLimit-Remaining: 49",
        "X-RateLimit-Reset: 1893456000",
        "X-RateLimit-Reset-After: 1.0",
        "X-RateLimit-Bucket: verify-bucket",
    ]
    if body:
        hdrs.append(f"Content-Type: {content_type}")
    if extra_headers:
        for k, v in extra_headers.items():
            hdrs.append(f"{k}: {v}")
    raw = ("\r\n".join(hdrs) + "\r\n\r\n").encode("iso-8859-1") + body
    sock.sendall(raw)


def parse_json_or_multipart(headers: dict[str, str], body: bytes) -> Any:
    if not body:
        return None
    ctype = headers.get("content-type", "")
    if "application/json" in ctype:
        return json.loads(body.decode("utf-8"))
    if "multipart/form-data" in ctype:
        marker = b'name="payload_json"'
        idx = body.find(marker)
        if idx != -1:
            start = body.find(b"\r\n\r\n", idx)
            if start != -1:
                start += 4
                end = body.find(b"\r\n--", start)
                payload = body[start:end] if end != -1 else body[start:]
                return json.loads(payload.decode("utf-8"))
    try:
        return json.loads(body.decode("utf-8"))
    except Exception:
        return {"raw": body.decode("utf-8", errors="replace")}


def handle_rest_connection(tls_conn: ssl.SSLSocket, state: DiscordState) -> None:
    while True:
        req = read_http_request(tls_conn)
        if req is None:
            return
        method, target, headers, body = req
        parsed = urllib.parse.urlsplit(target)
        path = parsed.path
        query = urllib.parse.parse_qs(parsed.query)
        req_json = parse_json_or_multipart(headers, body)

        auth = headers.get("authorization", "")
        expected_auth = f"Bot {state.expected_token}"
        if auth != expected_auth:
            err = {"message": "401: Unauthorized", "code": 0}
            state.record_rest(method, path, 401, req_json, err)
            write_http_response(tls_conn, 401, "Unauthorized", json.dumps(err).encode("utf-8"))
            continue

        status, reason, resp_obj = dispatch_rest(method, path, query, req_json, state)
        state.record_rest(method, path, status, req_json, resp_obj)
        resp_bytes = b"" if resp_obj is None else json.dumps(resp_obj).encode("utf-8")
        write_http_response(tls_conn, status, reason, resp_bytes)
        if headers.get("connection", "").lower() == "close":
            return


def dispatch_rest(
    method: str, path: str, query: dict[str, list[str]], req_json: Any, state: DiscordState
) -> tuple[int, str, Any]:
    norm = path
    if norm.startswith("/api/v10"):
        norm = norm[len("/api/v10") :]
    elif norm.startswith("/api"):
        norm = norm[len("/api") :]

    # GET /users/@me
    if method == "GET" and norm == "/users/@me":
        return (
            200,
            "OK",
            {
                "id": BOT_ID,
                "username": BOT_USERNAME,
                "discriminator": "0",
                "global_name": BOT_USERNAME,
                "avatar": None,
                "bot": True,
                "mfa_enabled": True,
                "verified": True,
                "flags": 0,
            },
        )

    # GET /gateway or /gateway/bot
    if method == "GET" and norm in ("/gateway", "/gateway/bot"):
        return (
            200,
            "OK",
            {
                "url": "wss://gateway.discord.gg",
                "shards": 1,
                "session_start_limit": {
                    "total": 1000,
                    "remaining": 999,
                    "reset_after": 14400000,
                    "max_concurrency": 1,
                },
            },
        )

    # GET /oauth2/applications/@me or /applications/@me
    if method == "GET" and norm in ("/oauth2/applications/@me", "/applications/@me"):
        return (
            200,
            "OK",
            {
                "id": BOT_ID,
                "name": BOT_USERNAME,
                "bot_public": True,
                "bot_require_code_grant": False,
                "flags": 0,
            },
        )

    parts = [p for p in norm.split("/") if p]

    # PUT /applications/{app_id}/commands
    if method == "PUT" and len(parts) == 3 and parts[0] == "applications" and parts[2] == "commands":
        cmds = req_json if isinstance(req_json, list) else []
        stored = []
        for idx, cmd in enumerate(cmds, start=1):
            entry = dict(cmd)
            entry.setdefault("id", str(800000000000000000 + idx))
            entry.setdefault("application_id", BOT_ID)
            entry.setdefault("version", "1")
            entry.setdefault("type", 1)
            stored.append(entry)
        with state.cond:
            state.registered_commands = stored
            state.cond.notify_all()
        return 200, "OK", stored

    # POST /interactions/{id}/{token}/callback
    if method == "POST" and len(parts) == 4 and parts[0] == "interactions" and parts[3] == "callback":
        interaction_id = parts[1]
        data = req_json.get("data", {}) if isinstance(req_json, dict) else {}
        flags = int(data.get("flags", 0) or 0)
        reply_record = {
            "interaction_id": interaction_id,
            "type": req_json.get("type") if isinstance(req_json, dict) else None,
            "content": data.get("content"),
            "flags": flags,
            "ephemeral": bool(flags & 64),
            "embeds": data.get("embeds", []),
            "raw": req_json,
        }
        with state.cond:
            state.interaction_replies[interaction_id] = reply_record
            state.cond.notify_all()
        return 204, "No Content", None

    # GET /channels/{channel_id}
    if method == "GET" and len(parts) == 2 and parts[0] == "channels":
        ch_id = parts[1]
        if ch_id == DM_CHANNEL_ID:
            return (
                200,
                "OK",
                {
                    "id": DM_CHANNEL_ID,
                    "type": 1,
                    "recipients": [
                        {
                            "id": DEFAULT_USER_ID,
                            "username": DEFAULT_USERNAME,
                            "discriminator": "0",
                            "global_name": DEFAULT_GLOBAL_NAME,
                            "avatar": None,
                            "bot": False,
                        }
                    ],
                },
            )
        ch_name = "general" if ch_id == GENERAL_CHANNEL_ID else "secondary"
        return (
            200,
            "OK",
            {
                "id": ch_id,
                "type": 0,
                "guild_id": GUILD_ID,
                "name": ch_name,
                "position": 0,
                "permission_overwrites": [],
                "nsfw": False,
                "rate_limit_per_user": 0,
            },
        )

    # GET /channels/{channel_id}/messages
    if method == "GET" and len(parts) == 3 and parts[0] == "channels" and parts[2] == "messages":
        ch_id = parts[1]
        limit = int((query.get("limit") or ["50"])[0])
        with state.lock:
            msgs = list(state.channels.get(ch_id, []))
        # Discord returns newest first.
        msgs.reverse()
        return 200, "OK", msgs[:limit]

    # POST /channels/{channel_id}/messages
    if method == "POST" and len(parts) == 3 and parts[0] == "channels" and parts[2] == "messages":
        ch_id = parts[1]
        payload = req_json if isinstance(req_json, dict) else {}
        norm_embeds = []
        for emb in payload.get("embeds", []):
            e = dict(emb)
            e.setdefault("type", "rich")
            norm_embeds.append(e)
        msg = {
            "id": state.snowflakes.next_id(),
            "channel_id": ch_id,
            "guild_id": GUILD_ID if ch_id != DM_CHANNEL_ID else None,
            "author": {
                "id": BOT_ID,
                "username": BOT_USERNAME,
                "discriminator": "0",
                "global_name": BOT_USERNAME,
                "avatar": None,
                "bot": True,
            },
            "content": payload.get("content", ""),
            "timestamp": utc_now_iso(),
            "edited_timestamp": None,
            "tts": False,
            "mention_everyone": False,
            "mentions": [],
            "mention_roles": [],
            "attachments": [],
            "embeds": norm_embeds,
            "pinned": False,
            "type": 0,
        }
        with state.cond:
            state.channels.setdefault(ch_id, []).append(msg)
            state.cond.notify_all()
        return 200, "OK", msg

    # PATCH /channels/{channel_id}/messages/{message_id}
    if method == "PATCH" and len(parts) == 4 and parts[0] == "channels" and parts[2] == "messages":
        ch_id, msg_id = parts[1], parts[3]
        payload = req_json if isinstance(req_json, dict) else {}
        with state.cond:
            msgs = state.channels.get(ch_id, [])
            for msg in msgs:
                if msg["id"] == msg_id:
                    if "content" in payload:
                        msg["content"] = payload["content"]
                    if "embeds" in payload:
                        norm_embeds = []
                        for emb in payload["embeds"]:
                            e = dict(emb)
                            e.setdefault("type", "rich")
                            norm_embeds.append(e)
                        msg["embeds"] = norm_embeds
                    msg["edited_timestamp"] = utc_now_iso()
                    state.cond.notify_all()
                    return 200, "OK", msg
        return 404, "Not Found", {"message": "Unknown Message", "code": 10008}

    # DELETE /channels/{channel_id}/messages/{message_id}
    if method == "DELETE" and len(parts) == 4 and parts[0] == "channels" and parts[2] == "messages":
        ch_id, msg_id = parts[1], parts[3]
        with state.cond:
            msgs = state.channels.get(ch_id, [])
            before_len = len(msgs)
            state.channels[ch_id] = [m for m in msgs if m["id"] != msg_id]
            state.cond.notify_all()
            if len(state.channels[ch_id]) < before_len:
                return 204, "No Content", None
        return 404, "Not Found", {"message": "Unknown Message", "code": 10008}

    return 404, "Not Found", {"message": f"Unhandled mock route: {method} {norm}", "code": 0}


def read_ws_frame(sock: socket.socket) -> tuple[int, bytes] | None:
    try:
        hdr = read_exact(sock, 2)
    except (EOFError, OSError):
        return None
    b1, b2 = hdr[0], hdr[1]
    opcode = b1 & 0x0F
    masked = bool(b2 & 0x80)
    length = b2 & 0x7F
    if length == 126:
        length = struct.unpack("!H", read_exact(sock, 2))[0]
    elif length == 127:
        length = struct.unpack("!Q", read_exact(sock, 8))[0]
    mask_key = read_exact(sock, 4) if masked else b""
    payload = bytearray(read_exact(sock, length)) if length > 0 else bytearray()
    if masked:
        for i in range(length):
            payload[i] ^= mask_key[i % 4]
    return opcode, bytes(payload)


def handle_gateway_connection(tls_conn: ssl.SSLSocket, state: DiscordState) -> None:
    req = read_http_request(tls_conn)
    if req is None:
        return
    method, target, headers, _ = req
    if method != "GET" or headers.get("upgrade", "").lower() != "websocket":
        write_http_response(tls_conn, 400, "Bad Request", b"Expected WebSocket upgrade")
        return

    ws_key = headers.get("sec-websocket-key", "")
    accept = base64.b64encode(hashlib.sha1((ws_key + WS_MAGIC).encode("ascii")).digest()).decode("ascii")
    upgrade_resp = (
        "HTTP/1.1 101 Switching Protocols\r\n"
        "Upgrade: websocket\r\n"
        "Connection: Upgrade\r\n"
        f"Sec-WebSocket-Accept: {accept}\r\n"
        "\r\n"
    ).encode("ascii")
    tls_conn.sendall(upgrade_resp)

    parsed = urllib.parse.urlsplit(target)
    query = urllib.parse.parse_qs(parsed.query)
    use_zlib = (query.get("compress") or [""])[0] == "zlib-stream"

    session = GatewaySession(tls_conn, use_zlib=use_zlib)
    with state.cond:
        state.gateway_session = session
        state.gateway_ready = False
        state.cond.notify_all()

    try:
        # Send HELLO (op 10)
        session.send_json({"op": 10, "d": {"heartbeat_interval": 45000}})

        while True:
            frame = read_ws_frame(tls_conn)
            if frame is None:
                break
            opcode, payload = frame
            if opcode == 0x8:  # CLOSE
                session.send_close(1000, "bye")
                break
            if opcode == 0x9:  # PING
                session.send_pong(payload)
                continue
            if opcode not in (0x1, 0x2):
                continue

            msg = json.loads(payload.decode("utf-8"))
            op = msg.get("op")
            d = msg.get("d")

            if op == 1:  # HEARTBEAT
                session.send_json({"op": 11})
            elif op == 2:  # IDENTIFY
                token = str((d or {}).get("token", ""))
                if token.startswith("Bot "):
                    token = token[4:]
                if token != state.expected_token:
                    session.send_close(4004, "Authentication failed")
                    break
                intents = int((d or {}).get("intents", 0))
                session.send_dispatch(
                    "READY",
                    {
                        "v": 10,
                        "user": {
                            "id": BOT_ID,
                            "username": BOT_USERNAME,
                            "discriminator": "0",
                            "global_name": BOT_USERNAME,
                            "avatar": None,
                            "bot": True,
                            "verified": True,
                            "mfa_enabled": True,
                            "flags": 0,
                        },
                        "guilds": [{"id": GUILD_ID, "unavailable": True}],
                        "private_channels": [],
                        "session_id": "verify-session-1",
                        "resume_gateway_url": "wss://gateway.discord.gg",
                        "application": {"id": BOT_ID, "flags": 0},
                    },
                )
                session.send_dispatch(
                    "GUILD_CREATE",
                    {
                        "id": GUILD_ID,
                        "name": GUILD_NAME,
                        "owner_id": DEFAULT_USER_ID,
                        "afk_timeout": 300,
                        "verification_level": 0,
                        "default_message_notifications": 0,
                        "explicit_content_filter": 0,
                        "roles": [
                            {
                                "id": GUILD_ID,
                                "name": "@everyone",
                                "permissions": "8",
                                "position": 0,
                                "color": 0,
                                "colors": {
                                    "primary_color": 0,
                                    "secondary_color": None,
                                    "tertiary_color": None,
                                },
                                "hoist": False,
                                "managed": False,
                                "mentionable": False,
                            }
                        ],
                        "emojis": [],
                        "stickers": [],
                        "features": [],
                        "mfa_level": 0,
                        "system_channel_flags": 0,
                        "premium_tier": 0,
                        "preferred_locale": "ko",
                        "nsfw_level": 0,
                        "member_count": 2,
                        "large": False,
                        "unavailable": False,
                        "guild_scheduled_events": [],
                        "stage_instances": [],
                        "soundboard_sounds": [],
                        "members": [
                            {
                                "user": {
                                    "id": BOT_ID,
                                    "username": BOT_USERNAME,
                                    "discriminator": "0",
                                    "global_name": BOT_USERNAME,
                                    "avatar": None,
                                    "bot": True,
                                },
                                "roles": [],
                                "joined_at": "2026-01-01T00:00:00.000000+00:00",
                                "deaf": False,
                                "mute": False,
                            },
                            {
                                "user": {
                                    "id": DEFAULT_USER_ID,
                                    "username": DEFAULT_USERNAME,
                                    "discriminator": "0",
                                    "global_name": DEFAULT_GLOBAL_NAME,
                                    "avatar": None,
                                    "bot": False,
                                },
                                "nick": DEFAULT_NICKNAME,
                                "roles": [],
                                "joined_at": "2026-01-01T00:00:00.000000+00:00",
                                "deaf": False,
                                "mute": False,
                            },
                        ],
                        "channels": [
                            {
                                "id": GENERAL_CHANNEL_ID,
                                "type": 0,
                                "guild_id": GUILD_ID,
                                "name": "general",
                                "position": 0,
                                "permission_overwrites": [],
                                "nsfw": False,
                                "rate_limit_per_user": 0,
                            },
                            {
                                "id": SECONDARY_CHANNEL_ID,
                                "type": 0,
                                "guild_id": GUILD_ID,
                                "name": "secondary",
                                "position": 1,
                                "permission_overwrites": [],
                                "nsfw": False,
                                "rate_limit_per_user": 0,
                            },
                        ],
                        "threads": [],
                        "presences": [],
                        "voice_states": [],
                    },
                )
                with state.cond:
                    state.gateway_intents = intents
                    state.gateway_ready = True
                    state.cond.notify_all()
            elif op == 3:  # PRESENCE_UPDATE
                with state.cond:
                    state.presence_status = (d or {}).get("status")
                    state.cond.notify_all()
    finally:
        session.closed = True
        with state.cond:
            if state.gateway_session is session:
                state.gateway_ready = False
            state.cond.notify_all()


class SocksDiscordProxyServer(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True

    def __init__(self, server_address: tuple[str, int], ssl_ctx: ssl.SSLContext, state: DiscordState) -> None:
        self.ssl_ctx = ssl_ctx
        self.state = state
        super().__init__(server_address, SocksDiscordHandler)


class SocksDiscordHandler(socketserver.BaseRequestHandler):
    def handle(self) -> None:
        conn: socket.socket = self.request
        conn.settimeout(60.0)
        try:
            ver_nmethods = read_exact(conn, 2)
            if ver_nmethods[0] != 5:
                return
            _methods = read_exact(conn, ver_nmethods[1])
            # No-auth method selected
            conn.sendall(b"\x05\x00")

            req_hdr = read_exact(conn, 4)
            ver, cmd, _rsv, atyp = req_hdr
            if ver != 5 or cmd != 1:
                conn.sendall(b"\x05\x07\x00\x01\x00\x00\x00\x00\x00\x00")
                return

            if atyp == 1:
                host = socket.inet_ntoa(read_exact(conn, 4))
            elif atyp == 3:
                dlen = read_exact(conn, 1)[0]
                host = read_exact(conn, dlen).decode("ascii", errors="replace")
            elif atyp == 4:
                host = socket.inet_ntop(socket.AF_INET6, read_exact(conn, 16))
            else:
                conn.sendall(b"\x05\x08\x00\x01\x00\x00\x00\x00\x00\x00")
                return
            _port = struct.unpack("!H", read_exact(conn, 2))[0]

            # Reply SOCKS5 success
            conn.sendall(b"\x05\x00\x00\x01\x7f\x00\x00\x01\x00\x00")

            sni_holder: dict[str, str] = {"sni": host}

            def on_sni(ssl_sock: ssl.SSLSocket, server_name: str | None, _ctx: ssl.SSLContext) -> None:
                if server_name:
                    sni_holder["sni"] = server_name

            # Create per-connection SSLContext copy? Not needed; store sni on ssl_sock via wrapper.
            tls_conn = self.server.ssl_ctx.wrap_socket(conn, server_side=True)
            sni = getattr(tls_conn, "_verify_sni", None) or host
            tls_conn.settimeout(None)
            try:
                if "gateway" in sni:
                    handle_gateway_connection(tls_conn, self.server.state)
                else:
                    handle_rest_connection(tls_conn, self.server.state)
            finally:
                try:
                    tls_conn.close()
                except OSError:
                    pass
        except (EOFError, OSError, ssl.SSLError):
            pass


def make_control_handler(state: DiscordState):
    class ControlHandler(http.server.BaseHTTPRequestHandler):
        def log_message(self, fmt: str, *args: Any) -> None:
            sys.stderr.write(f"[control] {fmt % args}\n")

        def _send_json(self, status: int, obj: Any) -> None:
            raw = json.dumps(obj, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def _read_json(self) -> dict[str, Any]:
            length = int(self.headers.get("Content-Length", "0"))
            if length == 0:
                return {}
            return json.loads(self.rfile.read(length).decode("utf-8"))

        def do_GET(self) -> None:
            parsed = urllib.parse.urlsplit(self.path)
            path = parsed.path
            if path == "/status":
                self._send_json(200, state.status_snapshot())
                return
            if path == "/rest-log":
                with state.lock:
                    self._send_json(200, {"rest_log": list(state.rest_log)})
                return
            if path.startswith("/channel/") and path.endswith("/messages"):
                ch_id = path.split("/")[2]
                with state.lock:
                    self._send_json(200, {"channel_id": ch_id, "messages": list(state.channels.get(ch_id, []))})
                return
            self._send_json(404, {"error": f"Unknown control GET route: {path}"})

        def do_POST(self) -> None:
            parsed = urllib.parse.urlsplit(self.path)
            path = parsed.path
            body = self._read_json()

            if path == "/reset":
                state.reset(empty_channels=bool(body.get("empty_channels", False)))
                self._send_json(200, {"ok": True})
                return

            if path == "/dispatch/message":
                self._handle_dispatch_message(body)
                return

            if path == "/dispatch/slash":
                self._handle_dispatch_slash(body)
                return

            self._send_json(404, {"error": f"Unknown control POST route: {path}"})

        def _handle_dispatch_message(self, body: dict[str, Any]) -> None:
            with state.lock:
                session = state.gateway_session
                ready = state.gateway_ready
            if session is None or not ready:
                self._send_json(503, {"error": "Gateway not ready"})
                return

            is_dm = bool(body.get("dm", False))
            channel_id = str(body.get("channel_id") or (DM_CHANNEL_ID if is_dm else GENERAL_CHANNEL_ID))
            user_id = str(body.get("user_id") or DEFAULT_USER_ID)
            username = str(body.get("username") or DEFAULT_USERNAME)
            global_name = str(body.get("global_name") or username)
            nickname = body.get("nickname")
            is_bot = bool(body.get("bot", False))
            avatar = body.get("avatar")
            content = str(body.get("content", ""))
            wait_ms = int(body.get("wait_ms", 1200))
            expect_action = bool(body.get("expect_action", False))

            msg_id = state.snowflakes.next_id()
            msg_payload: dict[str, Any] = {
                "id": msg_id,
                "channel_id": channel_id,
                "author": {
                    "id": user_id,
                    "username": username,
                    "discriminator": "0",
                    "global_name": global_name,
                    "avatar": avatar,
                    "bot": is_bot,
                },
                "content": content,
                "timestamp": utc_now_iso(),
                "edited_timestamp": None,
                "tts": False,
                "mention_everyone": False,
                "mentions": [],
                "mention_roles": [],
                "attachments": [],
                "embeds": [],
                "pinned": False,
                "type": 0,
            }
            if not is_dm:
                msg_payload["guild_id"] = GUILD_ID
                msg_payload["member"] = {
                    "nick": nickname,
                    "roles": [],
                    "joined_at": "2026-01-01T00:00:00.000000+00:00",
                    "deaf": False,
                    "mute": False,
                }

            with state.cond:
                rest_start_idx = len(state.rest_log)
                state.channels.setdefault(channel_id, []).append(msg_payload)

            session.send_dispatch("MESSAGE_CREATE", msg_payload)

            deadline = time.monotonic() + (wait_ms / 1000.0)
            with state.cond:
                while time.monotonic() < deadline:
                    delta = state.rest_log[rest_start_idx:]
                    # When a conversion happens, the final REST call is POST or PATCH /channels/{id}/messages
                    has_final = any(
                        r["method"] in ("POST", "PATCH") and f"/channels/{channel_id}/messages" in r["path"]
                        for r in delta
                    )
                    if has_final:
                        # Small grace window for any trailing log/tx completion
                        state.cond.wait(timeout=0.15)
                        break
                    remaining = deadline - time.monotonic()
                    if remaining <= 0:
                        break
                    state.cond.wait(timeout=min(remaining, 0.1))

                rest_delta = list(state.rest_log[rest_start_idx:])
                channel_messages = list(state.channels.get(channel_id, []))

            deleted = any(
                r["method"] == "DELETE" and r["path"].endswith(f"/channels/{channel_id}/messages/{msg_id}")
                for r in rest_delta
            )
            sent_embeds = [
                r["response"]
                for r in rest_delta
                if r["method"] == "POST" and r["path"].endswith(f"/channels/{channel_id}/messages")
            ]
            edited_embeds = [
                r["response"]
                for r in rest_delta
                if r["method"] == "PATCH" and f"/channels/{channel_id}/messages/" in r["path"]
            ]

            self._send_json(
                200,
                {
                    "dispatched_message_id": msg_id,
                    "channel_id": channel_id,
                    "dm": is_dm,
                    "content": content,
                    "original_deleted": deleted,
                    "new_embed_messages": sent_embeds,
                    "edited_embed_messages": edited_embeds,
                    "rest_calls": rest_delta,
                    "channel_messages": channel_messages,
                },
            )

        def _handle_dispatch_slash(self, body: dict[str, Any]) -> None:
            with state.lock:
                session = state.gateway_session
                ready = state.gateway_ready
            if session is None or not ready:
                self._send_json(503, {"error": "Gateway not ready"})
                return

            command_name = str(body.get("command", ""))
            if not command_name:
                self._send_json(400, {"error": "Missing 'command'"})
                return

            in_guild = bool(body.get("in_guild", True))
            channel_id = str(body.get("channel_id") or (GENERAL_CHANNEL_ID if in_guild else DM_CHANNEL_ID))
            user_id = str(body.get("user_id") or DEFAULT_USER_ID)
            username = str(body.get("username") or DEFAULT_USERNAME)
            global_name = str(body.get("global_name") or username)
            nickname = body.get("nickname")
            options = body.get("options") or []
            timeout_ms = int(body.get("timeout_ms", 5000))

            interaction_id = state.snowflakes.next_id()
            user_obj = {
                "id": user_id,
                "username": username,
                "discriminator": "0",
                "global_name": global_name,
                "avatar": None,
                "bot": False,
            }
            payload: dict[str, Any] = {
                "id": interaction_id,
                "application_id": BOT_ID,
                "type": 2,
                "token": f"verify-interaction-token-{interaction_id}",
                "version": 1,
                "channel_id": channel_id,
                "channel": (
                    {
                        "id": channel_id,
                        "type": 0,
                        "guild_id": GUILD_ID,
                        "name": "general" if channel_id == GENERAL_CHANNEL_ID else "secondary",
                    }
                    if in_guild
                    else {"id": channel_id, "type": 1}
                ),
                "data": {
                    "id": "800000000000000001",
                    "name": command_name,
                    "type": 1,
                    "options": options,
                },
                "locale": "ko",
                "context": "0" if in_guild else "1",
                "authorizing_integration_owners": {"0": GUILD_ID} if in_guild else {"1": user_id},
                "app_permissions": "8",
                "entitlements": [],
            }
            if in_guild:
                payload["guild_id"] = GUILD_ID
                payload["guild"] = {"id": GUILD_ID, "locale": "ko", "features": []}
                payload["guild_locale"] = "ko"
                payload["member"] = {
                    "user": user_obj,
                    "nick": nickname,
                    "roles": [],
                    "permissions": "8",
                    "joined_at": "2026-01-01T00:00:00.000000+00:00",
                    "deaf": False,
                    "mute": False,
                }
            else:
                payload["user"] = user_obj

            with state.cond:
                rest_start_idx = len(state.rest_log)

            session.send_dispatch("INTERACTION_CREATE", payload)

            deadline = time.monotonic() + (timeout_ms / 1000.0)
            reply = None
            with state.cond:
                while time.monotonic() < deadline:
                    if interaction_id in state.interaction_replies:
                        reply = state.interaction_replies[interaction_id]
                        break
                    remaining = deadline - time.monotonic()
                    if remaining <= 0:
                        break
                    state.cond.wait(timeout=min(remaining, 0.1))
                rest_delta = list(state.rest_log[rest_start_idx:])

            if reply is None:
                self._send_json(
                    504,
                    {
                        "error": f"Timed out waiting for interaction callback for /{command_name}",
                        "interaction_id": interaction_id,
                        "rest_calls": rest_delta,
                    },
                )
                return

            self._send_json(
                200,
                {
                    "interaction_id": interaction_id,
                    "command": command_name,
                    "in_guild": in_guild,
                    "channel_id": channel_id,
                    "user_id": user_id,
                    "reply": reply,
                    "rest_calls": rest_delta,
                },
            )

    return ControlHandler


class ThreadingControlServer(socketserver.ThreadingMixIn, http.server.HTTPServer):
    allow_reuse_address = True
    daemon_threads = True


def build_ssl_context(cert_path: str, key_path: str) -> ssl.SSLContext:
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.load_cert_chain(certfile=cert_path, keyfile=key_path)

    def sni_callback(ssl_sock: ssl.SSLSocket, server_name: str | None, _ctx: ssl.SSLContext) -> None:
        setattr(ssl_sock, "_verify_sni", server_name or "")

    ctx.sni_callback = sni_callback
    return ctx


def main() -> int:
    parser = argparse.ArgumentParser(description="Local Discord API/Gateway simulator for KorConverterBot verification")
    parser.add_argument("--socks-port", type=int, required=True)
    parser.add_argument("--control-port", type=int, required=True)
    parser.add_argument("--cert", required=True)
    parser.add_argument("--key", required=True)
    parser.add_argument("--token", required=True)
    args = parser.parse_args()

    state = DiscordState(expected_token=args.token)
    ssl_ctx = build_ssl_context(args.cert, args.key)

    socks_server = SocksDiscordProxyServer(("127.0.0.1", args.socks_port), ssl_ctx, state)
    control_server = ThreadingControlServer(("127.0.0.1", args.control_port), make_control_handler(state))

    stop_event = threading.Event()

    def handle_sig(_signum: int, _frame: Any) -> None:
        stop_event.set()
        threading.Thread(target=socks_server.shutdown, daemon=True).start()
        threading.Thread(target=control_server.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, handle_sig)
    signal.signal(signal.SIGINT, handle_sig)

    t1 = threading.Thread(target=socks_server.serve_forever, daemon=True)
    t2 = threading.Thread(target=control_server.serve_forever, daemon=True)
    t1.start()
    t2.start()

    sys.stderr.write(
        f"[discord_sim] READY socks=127.0.0.1:{args.socks_port} control=127.0.0.1:{args.control_port}\n"
    )
    sys.stderr.flush()

    while not stop_event.is_set():
        stop_event.wait(timeout=0.5)

    socks_server.server_close()
    control_server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
