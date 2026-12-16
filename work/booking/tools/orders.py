#!/usr/bin/env python3
"""导出某天所有订单的详情，只读。

用法：python3 -I work/booking/tools/orders.py
数据来自 work/booking/data/result.json 和订单详情接口；手机号按 App 样式隐去中间四位。
"""
import os
import sys
import unicodedata

HERE = os.path.dirname(os.path.abspath(__file__))
BOOKING = os.path.dirname(HERE)
sys.path.insert(0, BOOKING)

SECRETS_DIR = os.path.join(BOOKING, "secrets")
RESULT_FILE = os.path.join(BOOKING, "data", "result.json")

WORKTREE_HINT = (
    "没有找到凭证或结果文件。若在 worktree 里，先接主仓库：\n"
    "  ln -s <主仓库>/work/booking/{secrets,data} work/booking/"
)

STATUS_ZH = {"UNVERIFIED": "未核销", "VERIFIED": "已核销"}


def die(msg):
    print(msg, file=sys.stderr)
    sys.exit(2)


def preflight():
    if not os.path.exists(os.path.join(SECRETS_DIR, "token.txt")):
        die(WORKTREE_HINT)
    if not os.path.exists(RESULT_FILE):
        die("没有 %s；先跑完抢场脚本再导出。" % RESULT_FILE)


preflight()
import grab  # noqa: E402  确认目录齐全后再导入，避免在 worktree 里凭空建出空目录
from tools import api  # noqa: E402


def width(text):
    return sum(2 if unicodedata.east_asian_width(ch) in "WF" else 1 for ch in text)


def pad(text, n):
    return text + " " * max(0, n - width(text))


def main():
    result = grab.jload(open(RESULT_FILE, encoding="utf-8").read()) or {}
    orders = result.get("orders") or []
    if not orders:
        die("result.json 里没有订单。")

    accounts = {a.name: a for a in grab.load_accounts()}
    rows = []
    for o in orders:
        acct = accounts.get(o.get("account"))
        if acct is None:
            print("跳过：%s 的凭证不在 secrets 里" % o.get("account"), file=sys.stderr)
            continue
        try:
            d = api.fetch_detail(acct, o["orderId"])
        except Exception as e:
            print("跳过：%s" % e, file=sys.stderr)
            continue
        item = (d.get("orderItems") or [{}])[0]
        rows.append([
            acct.name,
            d.get("memberName") or "",
            api.mask_phone(d.get("memberPhone")),
            item.get("placeName") or "",
            "%s-%s" % (api.hm(item["startTime"]), api.hm(item["endTime"])),
            d.get("orderCode") or "",
            STATUS_ZH.get(item.get("orderItemStatus"), item.get("orderItemStatus") or ""),
            api.fmt(d["paidTime"]) if d.get("paidTime") else "",
        ])
    rows.sort(key=lambda r: (r[4], r[3]))

    header = ["账号", "核销人", "手机", "场地", "时段", "订单编号", "状态", "支付时间"]
    table = [header] + rows
    widths = [max(width(str(row[i])) for row in table) for i in range(len(header))]
    print("日期：%s，共 %d 单" % (result.get("date", "?"), len(rows)))
    for row in table:
        print("  ".join(pad(str(row[i]), widths[i]) for i in range(len(header))).rstrip())


if __name__ == "__main__":
    main()
