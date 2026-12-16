"""卡密存储与校验逻辑（标准库 SQLite）。

服务脚本 server.py 和本机管理脚本 admin.py 共用。
数据库只存卡密的 SHA-256 哈希和序号，不存明文卡密。
"""

from __future__ import annotations

import hashlib
import re
import secrets
import sqlite3
from datetime import datetime, timezone
from pathlib import Path

# 去掉容易看错的 I、O、0、1，方便手抄。
ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
RANDOM_GROUPS = 2
RANDOM_GROUP_LEN = 4
PREFIX = "REA"

# 规范化后（去掉空白和连字符、转大写）的卡密：REA + 序号 + 8 位随机字符。
NORMALIZED_RE = re.compile(r"^REA(\d{4,})([A-Z0-9]{%d})$" % (RANDOM_GROUPS * RANDOM_GROUP_LEN))
SERIAL_MIN_WIDTH = 4

SCHEMA = """
CREATE TABLE IF NOT EXISTS cardkeys (
    serial      TEXT PRIMARY KEY,
    key_hash    TEXT NOT NULL UNIQUE,
    label       TEXT NOT NULL DEFAULT '',
    status      TEXT NOT NULL DEFAULT 'enabled' CHECK (status IN ('enabled', 'disabled')),
    created_at  TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS activations (
    serial              TEXT NOT NULL REFERENCES cardkeys(serial),
    install_id          TEXT NOT NULL,
    first_activated_at  TEXT NOT NULL,
    last_verified_at    TEXT NOT NULL,
    PRIMARY KEY (serial, install_id)
);
CREATE TABLE IF NOT EXISTS meta (
    key    TEXT PRIMARY KEY,
    value  TEXT NOT NULL
);
"""


def utc_now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def normalize_card_key(raw: str) -> str:
    """去掉所有空白和连字符并转大写，用户带不带连字符都能识别。"""
    return re.sub(r"[\s-]+", "", raw).upper()


def format_card_key(serial: int, random_part: str) -> str:
    s = str(serial).zfill(SERIAL_MIN_WIDTH)
    groups = [
        random_part[i * RANDOM_GROUP_LEN : (i + 1) * RANDOM_GROUP_LEN]
        for i in range(RANDOM_GROUPS)
    ]
    return "-".join([PREFIX, s, *groups])


def hash_card_key(raw: str) -> str:
    return hashlib.sha256(normalize_card_key(raw).encode("utf-8")).hexdigest()


def mask_card_key(raw: str) -> str:
    """日志里用的打码形式，不写出完整卡密。"""
    cleaned = normalize_card_key(raw)
    if not cleaned:
        return "***"
    if len(cleaned) <= 6:
        return "***"
    return f"{cleaned[:3]}***{cleaned[-2:]}"


def connect(db_path: str | Path) -> sqlite3.Connection:
    conn = sqlite3.connect(str(db_path), timeout=10.0, isolation_level=None)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA busy_timeout = 10000")
    conn.execute("PRAGMA foreign_keys = ON")
    conn.execute("PRAGMA journal_mode = WAL")
    return conn


def init_db(conn: sqlite3.Connection) -> None:
    conn.executescript(SCHEMA)


def _next_serial(conn: sqlite3.Connection) -> int:
    row = conn.execute("SELECT value FROM meta WHERE key = 'next_serial'").fetchone()
    if row is not None:
        return int(row["value"])
    row = conn.execute(
        "SELECT MAX(CAST(serial AS INTEGER)) AS m FROM cardkeys"
    ).fetchone()
    return (int(row["m"]) if row and row["m"] is not None else 0) + 1


def create_cards(
    conn: sqlite3.Connection, count: int, label: str = ""
) -> list[tuple[str, str]]:
    """生成 count 张卡密，返回 [(序号, 明文卡密)]。明文只在此刻出现一次。"""
    if count < 1:
        raise ValueError("count 必须大于 0")
    created_at = utc_now()
    result: list[tuple[str, str]] = []
    conn.execute("BEGIN IMMEDIATE")
    try:
        serial_no = _next_serial(conn)
        for _ in range(count):
            while True:
                random_part = "".join(
                    secrets.choice(ALPHABET)
                    for _ in range(RANDOM_GROUPS * RANDOM_GROUP_LEN)
                )
                plaintext = format_card_key(serial_no, random_part)
                key_hash = hash_card_key(plaintext)
                serial = str(serial_no).zfill(SERIAL_MIN_WIDTH)
                try:
                    conn.execute(
                        "INSERT INTO cardkeys (serial, key_hash, label, status, created_at)"
                        " VALUES (?, ?, ?, 'enabled', ?)",
                        (serial, key_hash, label, created_at),
                    )
                    break
                except sqlite3.IntegrityError:
                    # 哈希碰撞几乎不可能，重抽随机部分即可。
                    continue
            result.append((serial, plaintext))
            serial_no += 1
        conn.execute(
            "INSERT INTO meta (key, value) VALUES ('next_serial', ?)"
            " ON CONFLICT(key) DO UPDATE SET value = excluded.value",
            (str(serial_no),),
        )
        conn.execute("COMMIT")
    except BaseException:
        conn.execute("ROLLBACK")
        raise
    return result


def find_card(conn: sqlite3.Connection, raw_card_key: str) -> sqlite3.Row | None:
    return conn.execute(
        "SELECT serial, status FROM cardkeys WHERE key_hash = ?",
        (hash_card_key(raw_card_key),),
    ).fetchone()


def activate(conn: sqlite3.Connection, raw_card_key: str, install_id: str) -> dict:
    """校验卡密并记录激活。返回 API 响应体的 dict。"""
    normalized = normalize_card_key(raw_card_key)
    if not NORMALIZED_RE.match(normalized):
        return {"valid": False, "reason": "invalid"}
    card = find_card(conn, raw_card_key)
    if card is None:
        return {"valid": False, "reason": "invalid"}
    if card["status"] != "enabled":
        return {"valid": False, "reason": "disabled"}
    now = utc_now()
    conn.execute("BEGIN IMMEDIATE")
    try:
        conn.execute(
            "INSERT INTO activations (serial, install_id, first_activated_at, last_verified_at)"
            " VALUES (?, ?, ?, ?)"
            " ON CONFLICT(serial, install_id) DO UPDATE SET last_verified_at = excluded.last_verified_at",
            (card["serial"], install_id, now, now),
        )
        conn.execute("COMMIT")
    except BaseException:
        conn.execute("ROLLBACK")
        raise
    return {"valid": True, "serial": card["serial"]}


def list_cards(conn: sqlite3.Connection) -> list[sqlite3.Row]:
    return conn.execute(
        "SELECT c.serial, c.label, c.status, c.created_at,"
        "       (SELECT COUNT(*) FROM activations a WHERE a.serial = c.serial) AS activations"
        " FROM cardkeys c ORDER BY CAST(c.serial AS INTEGER)"
    ).fetchall()


def get_card(conn: sqlite3.Connection, serial: str) -> sqlite3.Row | None:
    return conn.execute(
        "SELECT serial, label, status, created_at FROM cardkeys WHERE serial = ?",
        (serial,),
    ).fetchone()


def set_status(conn: sqlite3.Connection, serial: str, status: str) -> bool:
    if status not in ("enabled", "disabled"):
        raise ValueError("status 只能是 enabled 或 disabled")
    cur = conn.execute(
        "UPDATE cardkeys SET status = ? WHERE serial = ?", (status, serial)
    )
    return cur.rowcount > 0


def list_activations(conn: sqlite3.Connection, serial: str) -> list[sqlite3.Row]:
    return conn.execute(
        "SELECT install_id, first_activated_at, last_verified_at"
        " FROM activations WHERE serial = ?"
        " ORDER BY first_activated_at, install_id",
        (serial,),
    ).fetchall()
