#!/usr/bin/env python3
"""卡密管理命令（只在服务器本机通过 workbench 执行，不暴露公网）。

用法：
  admin.py create --count N [--label 标签]
  admin.py list
  admin.py disable --serial 0001
  admin.py enable --serial 0001
  admin.py activations --serial 0001

数据库默认同目录 cardkeys.db（可用 REA_CARDKEY_DB 覆盖）。
"""

from __future__ import annotations

import argparse
import os
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
import store  # noqa: E402

DB_PATH = os.environ.get(
    "REA_CARDKEY_DB", str(Path(__file__).resolve().parent / "cardkeys.db")
)


def _open():
    conn = store.connect(DB_PATH)
    store.init_db(conn)
    return conn


def _normalize_serial(raw: str) -> str:
    s = raw.strip()
    if not s.isdigit() or len(s) > 12:
        raise SystemExit(f"序号格式不对：{raw!r}（应为数字，如 0001）")
    return s.zfill(store.SERIAL_MIN_WIDTH)


def cmd_create(args) -> int:
    count = args.count
    if count is None and args.card is None:
        raise SystemExit("create 需要 --count N 或 --card <序号> --show")
    if args.card is not None:
        # 明文卡密只在创建时输出一次，之后无法查看；这里明确拒绝，避免误解。
        raise SystemExit("卡密明文只在创建时输出一次，无法事后查看；请重新 create。")
    conn = _open()
    try:
        cards = store.create_cards(conn, count, args.label or "")
    finally:
        conn.close()
    print("序号\t标签\t状态\t卡密（仅此一次显示，请立即保存）")
    for serial, plaintext in cards:
        print(f"{serial}\t{args.label or ''}\tenabled\t{plaintext}")
    print(f"已创建 {len(cards)} 张卡密；数据库只保存哈希，明文无法再查出。")
    return 0


def cmd_list(args) -> int:
    conn = _open()
    try:
        rows = store.list_cards(conn)
    finally:
        conn.close()
    print("序号\t标签\t状态\t激活次数\t创建时间")
    for r in rows:
        print(
            f"{r['serial']}\t{r['label']}\t{r['status']}\t{r['activations']}\t{r['created_at']}"
        )
    print(f"共 {len(rows)} 张卡密。")
    return 0


def _set_status(args, status: str) -> int:
    serial = _normalize_serial(args.serial)
    conn = _open()
    try:
        card = store.get_card(conn, serial)
        if card is None:
            raise SystemExit(f"找不到序号 {serial}")
        changed = store.set_status(conn, serial, status)
    finally:
        conn.close()
    if not changed:
        raise SystemExit(f"找不到序号 {serial}")
    print(f"序号 {serial} 已{'停用' if status == 'disabled' else '启用'}。")
    return 0


def cmd_disable(args) -> int:
    return _set_status(args, "disabled")


def cmd_enable(args) -> int:
    return _set_status(args, "enabled")


def cmd_activations(args) -> int:
    serial = _normalize_serial(args.serial)
    conn = _open()
    try:
        card = store.get_card(conn, serial)
        if card is None:
            raise SystemExit(f"找不到序号 {serial}")
        rows = store.list_activations(conn, serial)
    finally:
        conn.close()
    print(f"序号 {serial}（{card['status']}）共 {len(rows)} 个不同安装编号：")
    print("install_id\t首次激活\t最后验证")
    for r in rows:
        print(f"{r['install_id']}\t{r['first_activated_at']}\t{r['last_verified_at']}")
    return 0


def build_parser() -> argparse.ArgumentParser:
    p = argparse.ArgumentParser(prog="admin.py", description="rea羽毛球 卡密管理")
    sub = p.add_subparsers(dest="command", required=True)

    c = sub.add_parser("create", help="生成卡密，明文只输出一次")
    c.add_argument("--count", type=int, default=None, help="生成数量")
    c.add_argument("--label", default="", help="标签（可选）")
    c.add_argument("--card", default=None, help=argparse.SUPPRESS)
    c.add_argument("--show", action="store_true", help=argparse.SUPPRESS)
    c.set_defaults(func=cmd_create)

    l = sub.add_parser("list", help="列出卡密")
    l.set_defaults(func=cmd_list)

    d = sub.add_parser("disable", help="停用卡密")
    d.add_argument("--serial", required=True)
    d.set_defaults(func=cmd_disable)

    e = sub.add_parser("enable", help="启用卡密")
    e.add_argument("--serial", required=True)
    e.set_defaults(func=cmd_enable)

    a = sub.add_parser("activations", help="查看某张卡密的激活记录")
    a.add_argument("--serial", required=True)
    a.set_defaults(func=cmd_activations)
    return p


def main(argv: list[str] | None = None) -> int:
    args = build_parser().parse_args(argv)
    return args.func(args)


if __name__ == "__main__":
    raise SystemExit(main())
