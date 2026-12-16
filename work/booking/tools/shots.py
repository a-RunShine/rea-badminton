#!/usr/bin/env python3
"""把每单的订单详情页截成手机尺寸 PNG，只读。

用法：
  python3 -I work/booking/tools/shots.py            # 姓名打码（默认）
  python3 -I work/booking/tools/shots.py --no-blur  # 保留姓名原样

输出：work/booking/data/screenshots/<日期>/账号N-<月日>-<时段>-<场地>.png
文件名不含姓名或学号；截图走系统 Chrome，不需要 playwright install。
"""
import argparse
import datetime
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
BOOKING = os.path.dirname(HERE)
sys.path.insert(0, BOOKING)

SECRETS_DIR = os.path.join(BOOKING, "secrets")
DATA_DIR = os.path.join(BOOKING, "data")
RESULT_FILE = os.path.join(DATA_DIR, "result.json")
H5_DETAIL = "http://zhcgm.swun.edu.cn/pages/orders/detail?orderId=%s"

WORKTREE_HINT = (
    "没有找到凭证或结果文件。若在 worktree 里，先接主仓库：\n"
    "  ln -s <主仓库>/work/booking/{secrets,data} work/booking/"
)


def die(msg):
    print(msg, file=sys.stderr)
    sys.exit(2)


def preflight():
    if not os.path.exists(os.path.join(SECRETS_DIR, "token.txt")):
        die(WORKTREE_HINT)
    if not os.path.exists(RESULT_FILE):
        die("没有 %s；先跑完抢场脚本再截图。" % RESULT_FILE)


preflight()
import grab  # noqa: E402  确认目录齐全后再导入，避免在 worktree 里凭空建出空目录
from tools import api  # noqa: E402
from tools.naming import shot_filename  # noqa: E402

BLUR_JS = """
(name) => {
  const w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
  let n;
  while ((n = w.nextNode())) {
    if (n.textContent.trim() === name) { n.parentElement.style.filter = 'blur(8px)'; }
  }
}
"""


def collect_jobs(accounts):
    result = grab.jload(open(RESULT_FILE, encoding="utf-8").read()) or {}
    orders = result.get("orders") or []
    if not orders:
        die("result.json 里没有订单。")

    jobs, failed = [], 0
    for o in orders:
        acct = accounts.get(o.get("account"))
        if acct is None:
            print("跳过：%s 的凭证不在 secrets 里" % o.get("account"), file=sys.stderr)
            failed += 1
            continue
        try:
            d = api.fetch_detail(acct, o["orderId"])
        except Exception as e:
            print("跳过：%s" % e, file=sys.stderr)
            failed += 1
            continue
        item = (d.get("orderItems") or [{}])[0]
        start = datetime.datetime.fromtimestamp(item["startTime"] / 1000)
        jobs.append((start, acct, d, item, o["orderId"]))
    jobs.sort(key=lambda j: (j[0], j[3].get("placeName") or ""))
    return result.get("date") or datetime.date.today().isoformat(), jobs, failed


def shoot(jobs, date, out_dir, blur):
    from playwright.sync_api import sync_playwright

    with sync_playwright() as p:
        try:
            browser = p.chromium.launch(channel="chrome")
        except Exception as e:
            die("启动 Chrome 失败（需要本机装 Google Chrome）：%s" % e)
        for start, acct, d, item, order_id in jobs:
            ctx = browser.new_context(
                viewport={"width": 390, "height": 844}, device_scale_factor=3, is_mobile=True
            )
            user_info = {
                "name": d.get("memberName") or "",
                "telephone": d.get("memberPhone") or "",
                "province": "",
                "city": "",
                "area": "",
                "address": "",
            }
            ctx.add_init_script(
                "localStorage.setItem('accessToken', %s);"
                "localStorage.setItem('userInfo', %s);"
                % (
                    json.dumps(acct.token),
                    json.dumps(
                        json.dumps({"type": "object", "data": user_info}, ensure_ascii=False),
                        ensure_ascii=False,
                    ),
                )
            )
            page = ctx.new_page()
            page.goto(H5_DETAIL % order_id, wait_until="networkidle", timeout=30000)
            code = d.get("orderCode") or ""
            page.wait_for_function(
                "document.body.innerText.includes(%s)" % json.dumps(code), timeout=15000
            )
            page.wait_for_timeout(800)
            if blur and user_info["name"]:
                page.evaluate(BLUR_JS, user_info["name"])
                page.wait_for_timeout(200)
            path = os.path.join(out_dir, shot_filename(acct.name, start, item.get("placeName")))
            page.screenshot(path=path, full_page=True)
            print(path)
            ctx.close()
        browser.close()


def main():
    ap = argparse.ArgumentParser(description="把每单的订单详情页截成 PNG（只读）")
    ap.add_argument("--no-blur", action="store_true", help="保留姓名原样")
    args = ap.parse_args()

    try:
        from playwright.sync_api import sync_playwright  # noqa: F401
    except ImportError:
        die("缺少 playwright：pip install playwright（浏览器用系统 Chrome，不用 playwright install）")

    accounts = {a.name: a for a in grab.load_accounts()}
    date, jobs, failed = collect_jobs(accounts)
    if not jobs:
        die("没有可截图的订单。")

    out_dir = os.path.join(DATA_DIR, "screenshots", date)
    os.makedirs(out_dir, exist_ok=True)
    print("日期：%s，%d 单 -> %s" % (date, len(jobs), out_dir))
    shoot(jobs, date, out_dir, blur=not args.no_blur)
    if failed:
        sys.exit(1)


if __name__ == "__main__":
    main()
