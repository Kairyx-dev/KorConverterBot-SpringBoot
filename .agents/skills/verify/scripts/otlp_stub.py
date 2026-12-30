#!/usr/bin/env python3
"""Lightweight local OTLP/HTTP Protobuf receiver stub for KorConverterBot verification.

Listens on localhost and accepts OpenObserve-compatible OTLP/HTTP endpoints:
  - POST /api/default/v1/logs
  - POST /api/default/v1/metrics
  - POST /api/default/v1/traces

Records per-signal request counts, payload sizes, gzip validity, and HTTP headers
(Authorization, stream-name, Content-Encoding, Content-Type), and exposes them via
GET /_summary and GET /health.
"""

from __future__ import annotations

import argparse
import gzip
import json
import signal
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any
from urllib.parse import urlsplit


SIGNAL_PATHS = {
    "/api/default/v1/logs": "logs",
    "/api/default/v1/metrics": "metrics",
    "/api/default/v1/traces": "traces",
}

TRACKED_HEADERS = (
    "authorization",
    "stream-name",
    "content-encoding",
    "content-type",
)


class OtlpStore:
    def __init__(self) -> None:
        self._lock = threading.Lock()
        self._signals: dict[str, dict[str, Any]] = {}
        self._other_requests: list[dict[str, Any]] = []
        self.reset()

    def reset(self) -> None:
        with self._lock:
            self._signals = {
                sig: {
                    "count": 0,
                    "total_bytes": 0,
                    "total_decompressed_bytes": 0,
                    "gzip_valid_count": 0,
                    "gzip_error_count": 0,
                    "headers": {h: set() for h in TRACKED_HEADERS},
                }
                for sig in ("logs", "metrics", "traces")
            }
            self._other_requests = []

    def record_signal(
        self,
        signal_name: str,
        raw_body: bytes,
        headers: dict[str, str],
    ) -> None:
        content_encoding = headers.get("content-encoding", "").lower()
        decompressed_len = len(raw_body)
        gzip_valid = False
        gzip_error = False
        if "gzip" in content_encoding:
            try:
                decompressed = gzip.decompress(raw_body)
                decompressed_len = len(decompressed)
                gzip_valid = True
            except Exception:
                gzip_error = True

        with self._lock:
            entry = self._signals[signal_name]
            entry["count"] += 1
            entry["total_bytes"] += len(raw_body)
            entry["total_decompressed_bytes"] += decompressed_len
            if gzip_valid:
                entry["gzip_valid_count"] += 1
            if gzip_error:
                entry["gzip_error_count"] += 1
            for h in TRACKED_HEADERS:
                val = headers.get(h)
                if val is not None:
                    entry["headers"][h].add(val)

    def record_other(self, method: str, path: str) -> None:
        with self._lock:
            if len(self._other_requests) < 50:
                self._other_requests.append({"method": method, "path": path})

    def summary(self) -> dict[str, Any]:
        with self._lock:
            signals_out: dict[str, Any] = {}
            for sig, entry in self._signals.items():
                signals_out[sig] = {
                    "count": entry["count"],
                    "total_bytes": entry["total_bytes"],
                    "total_decompressed_bytes": entry["total_decompressed_bytes"],
                    "gzip_valid_count": entry["gzip_valid_count"],
                    "gzip_error_count": entry["gzip_error_count"],
                    "headers": {h: sorted(vals) for h, vals in entry["headers"].items()},
                }
            return {
                "signals": signals_out,
                "other_requests": list(self._other_requests),
            }


def make_handler(store: OtlpStore) -> type[BaseHTTPRequestHandler]:
    class OtlpHandler(BaseHTTPRequestHandler):
        protocol_version = "HTTP/1.1"

        def log_message(self, fmt: str, *args: Any) -> None:
            sys.stderr.write(f"[otlp_stub] {self.address_string()} - {fmt % args}\n")
            sys.stderr.flush()

        def _read_body(self) -> bytes:
            transfer_encoding = self.headers.get("Transfer-Encoding", "").lower()
            if "chunked" in transfer_encoding:
                chunks: list[bytes] = []
                while True:
                    size_line = self.rfile.readline()
                    if not size_line:
                        break
                    size_str = size_line.split(b";", 1)[0].strip()
                    if not size_str:
                        continue
                    chunk_size = int(size_str, 16)
                    if chunk_size == 0:
                        # Consume trailing headers until empty line
                        while True:
                            trailer = self.rfile.readline()
                            if not trailer or trailer in (b"\r\n", b"\n"):
                                break
                        break
                    chunks.append(self.rfile.read(chunk_size))
                    self.rfile.readline()  # Consume trailing CRLF after chunk
                return b"".join(chunks)

            content_length = int(self.headers.get("Content-Length", "0") or "0")
            if content_length <= 0:
                return b""
            return self.rfile.read(content_length)

        def _send_json(self, status: int, payload: dict[str, Any]) -> None:
            body = (json.dumps(payload, indent=2, ensure_ascii=False) + "\n").encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self) -> None:
            path = urlsplit(self.path).path
            if path == "/health":
                self._send_json(200, {"status": "ok"})
                return
            if path == "/_summary":
                self._send_json(200, store.summary())
                return
            store.record_other("GET", path)
            self._send_json(404, {"error": "not found", "path": path})

        def do_POST(self) -> None:
            path = urlsplit(self.path).path
            raw_body = self._read_body()
            if path == "/_reset":
                store.reset()
                self._send_json(200, {"reset": True})
                return
            sig = SIGNAL_PATHS.get(path)
            if sig is not None:
                norm_headers = {k.lower(): v for k, v in self.headers.items()}
                store.record_signal(sig, raw_body, norm_headers)
                # Empty Protobuf response is valid for Export{Logs,Metrics,Trace}ServiceResponse
                self.send_response(200)
                self.send_header("Content-Type", "application/x-protobuf")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            store.record_other("POST", path)
            self._send_json(404, {"error": "not found", "path": path})

    return OtlpHandler


def main() -> int:
    parser = argparse.ArgumentParser(description="Local OTLP/HTTP Protobuf receiver stub")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, required=True)
    args = parser.parse_args()

    store = OtlpStore()
    server = ThreadingHTTPServer((args.host, args.port), make_handler(store))
    server.daemon_threads = True

    def _shutdown(signum: int, _frame: Any) -> None:
        threading.Thread(target=server.shutdown, daemon=True).start()

    signal.signal(signal.SIGTERM, _shutdown)
    signal.signal(signal.SIGINT, _shutdown)

    sys.stderr.write(f"[otlp_stub] Listening on http://{args.host}:{args.port}\n")
    sys.stderr.flush()
    try:
        server.serve_forever()
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
