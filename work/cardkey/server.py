#!/usr/bin/env python3
"""rea羽毛球 卡密校验 HTTPS 服务（Python 3 标准库）。

只暴露两个接口：
  GET  /healthz           -> {"ok":true}
  POST /api/v1/activate   -> 校验卡密并记录激活

部署位置：服务器 /opt/rea-cardkey/server.py，由 systemd 管理。
配置用环境变量：
  REA_CARDKEY_DB     数据库路径（默认同目录 cardkeys.db）
  REA_CARDKEY_CERT   TLS 证书路径（默认同目录 tls/server.crt）
  REA_CARDKEY_KEY    TLS 私钥路径（默认同目录 tls/server.key）
  REA_CARDKEY_HOST   监听地址（默认 0.0.0.0）
  REA_CARDKEY_PORT   监听端口（默认 8443）
"""

from __future__ import annotations

import json
import logging
import os
import re
import ssl
import sys
import threading
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import store  # noqa: E402

BASE_DIR = Path(__file__).resolve().parent
DB_PATH = os.environ.get("REA_CARDKEY_DB", str(BASE_DIR / "cardkeys.db"))
CERT_PATH = os.environ.get("REA_CARDKEY_CERT", str(BASE_DIR / "tls" / "server.crt"))
KEY_PATH = os.environ.get("REA_CARDKEY_KEY", str(BASE_DIR / "tls" / "server.key"))
HOST = os.environ.get("REA_CARDKEY_HOST", "0.0.0.0")
PORT = int(os.environ.get("REA_CARDKEY_PORT", "8443"))

MAX_BODY_BYTES = 4096
MAX_INSTALL_ID_LEN = 100
MAX_CARD_KEY_LEN = 100

logging.basicConfig(
    level=logging.INFO,
    format="%(asctime)s %(levelname)s %(message)s",
    stream=sys.stdout,
)
log = logging.getLogger("rea-cardkey")

_db_lock = threading.Lock()


class BadRequest(Exception):
    def __init__(self, message: str):
        super().__init__(message)
        self.message = message


class CardKeyHandler(BaseHTTPRequestHandler):
    server_version = "rea-cardkey"
    sys_version = ""
    protocol_version = "HTTP/1.1"

    def setup(self) -> None:
        # TLS 握手放在每个连接自己的线程里做，慢客户端不会卡住主 accept 循环。
        try:
            self.request.do_handshake()
        except (ssl.SSLError, OSError):
            self.close_connection = True
            try:
                self.request.close()
            except OSError:
                pass
            raise
        super().setup()

    # ---------- helpers ----------
    def _send_json(self, status: int, payload: dict) -> None:
        body = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode(
            "utf-8"
        )
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        if status >= 400:
            # 请求体可能没读完（例如超大请求体），直接关连接，避免残留字节被当成下一个请求。
            self.send_header("Connection", "close")
            self.close_connection = True
        self.end_headers()
        self.wfile.write(body)

    def _read_body(self) -> bytes:
        # 支持 Content-Length；拒绝没有长度或过大的请求。
        raw_len = self.headers.get("Content-Length")
        if raw_len is None:
            raise BadRequest("missing Content-Length")
        try:
            length = int(raw_len)
        except ValueError:
            raise BadRequest("bad Content-Length")
        if length < 0 or length > MAX_BODY_BYTES:
            raise BadRequest("body too large")
        data = self.rfile.read(length)
        if len(data) != length:
            raise BadRequest("incomplete body")
        return data

    def log_message(self, fmt: str, *args) -> None:  # 去掉默认访问日志里的完整路径查询
        log.info("%s %s", self.address_string(), fmt % args)

    # ---------- routes ----------
    def do_GET(self) -> None:
        path = self.path.split("?", 1)[0]
        if path == "/healthz":
            self._send_json(200, {"ok": True})
        else:
            self._send_json(404, {"ok": False, "error": "not_found"})

    def do_POST(self) -> None:
        path = self.path.split("?", 1)[0]
        if path != "/api/v1/activate":
            self._send_json(404, {"ok": False, "error": "not_found"})
            return
        try:
            body = self._read_body()
            payload = self._parse_activate(body)
        except BadRequest as exc:
            self._send_json(400, {"valid": False, "error": exc.message})
            return
        except Exception:
            log.exception("bad request handling error")
            self._send_json(500, {"valid": False, "error": "internal_error"})
            return

        card_key = payload["card_key"]
        install_id = payload["install_id"]
        try:
            with _db_lock:
                conn = store.connect(DB_PATH)
                try:
                    result = store.activate(conn, card_key, install_id)
                finally:
                    conn.close()
        except Exception:
            log.exception("activate failed card=%s", store.mask_card_key(card_key))
            self._send_json(500, {"valid": False, "error": "internal_error"})
            return

        if result.get("valid"):
            log.info(
                "activate ok serial=%s install=%s",
                result.get("serial"),
                install_id[:8] + ("…" if len(install_id) > 8 else ""),
            )
        else:
            log.info(
                "activate rejected reason=%s card=%s",
                result.get("reason"),
                store.mask_card_key(card_key),
            )
        self._send_json(200, result)

    @staticmethod
    def _parse_activate(body: bytes) -> dict:
        try:
            data = json.loads(body.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            raise BadRequest("invalid JSON")
        if not isinstance(data, dict):
            raise BadRequest("JSON object expected")
        card_key = data.get("card_key")
        install_id = data.get("install_id")
        if not isinstance(card_key, str) or not card_key.strip():
            raise BadRequest("card_key must be a non-empty string")
        if len(card_key) > MAX_CARD_KEY_LEN:
            raise BadRequest("card_key too long")
        if not isinstance(install_id, str) or not install_id.strip():
            raise BadRequest("install_id must be a non-empty string")
        if len(install_id) > MAX_INSTALL_ID_LEN:
            raise BadRequest("install_id too long")
        if re.search(r"[\x00-\x1f\x7f]", install_id):
            raise BadRequest("install_id contains control characters")
        return {"card_key": card_key, "install_id": install_id.strip()}

    def do_PUT(self) -> None:
        self._method_not_allowed()

    def do_DELETE(self) -> None:
        self._method_not_allowed()

    def do_PATCH(self) -> None:
        self._method_not_allowed()

    def _method_not_allowed(self) -> None:
        self._send_json(405, {"ok": False, "error": "method_not_allowed"})


class CardKeyServer(ThreadingHTTPServer):
    allow_reuse_address = True
    daemon_threads = True
    request_queue_size = 64

    def handle_error(self, request, client_address) -> None:
        exc = sys.exc_info()[1]
        if isinstance(exc, (ssl.SSLError, ConnectionError, TimeoutError)):
            # 扫描器或客户端提前断开、TLS 握手失败：不打印堆栈。
            log.info("connection closed during TLS/HTTP: %s", type(exc).__name__)
            return
        log.exception("unhandled error from %s", client_address)


def build_server() -> CardKeyServer:
    conn = store.connect(DB_PATH)
    try:
        store.init_db(conn)
    finally:
        conn.close()

    httpd = CardKeyServer((HOST, PORT), CardKeyHandler)
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(certfile=CERT_PATH, keyfile=KEY_PATH)
    httpd.socket = ctx.wrap_socket(
        httpd.socket, server_side=True, do_handshake_on_connect=False
    )
    return httpd


def main() -> int:
    try:
        httpd = build_server()
    except Exception:
        log.exception("startup failed")
        return 1
    log.info("listening on https://%s:%d", HOST, PORT)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        httpd.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
