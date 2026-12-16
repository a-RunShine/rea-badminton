#!/usr/bin/env python3
# 西南民大场馆预约 · 抢场脚本（五账号轮换查场 + 并行下单）
#
# 规则（Issue #2，2026-12-07）：
#   - 17:30 和 17:58 各验证一次登录；只要还有一个能用就继续，全失效才停。
#   - 查场：五个账号轮换，每个账号自己隔 5.6 秒，账号之间错开 5.6/N 秒；
#     只查 1~6 号片区。
#   - 下单：每一轮按账号顺序给空闲账号各分一组互不重叠的连场，最多五单同时提交；
#     每个账号一单在途、自己 5.6 秒冷却；下单时这个账号不查场。
#   - 只订 18:00–22:00 的室内场次，18:10 后不再开新单（已发出的等结果）。
#   - 加 --shots 时，跑完用 tools/shots.py 出订单截图；出图失败不影响已抢到的订单。
#   - 只用标准库，不依赖第三方包。
import json, os, re, sys, time, urllib.request, urllib.parse, datetime, subprocess, itertools, threading, email.utils
from collections import Counter, namedtuple

try:
    import fcntl
except ImportError:  # 非 macOS/Linux 环境退化为不互斥
    fcntl = None

BASE = "http://zhcgm.swun.edu.cn/onesports-gateway"
HERE = os.path.dirname(os.path.abspath(__file__))
DATA_DIR = os.path.join(HERE, "data")
SECRETS_DIR = os.path.join(HERE, "secrets")
os.makedirs(DATA_DIR, exist_ok=True)
os.makedirs(SECRETS_DIR, exist_ok=True)
LOG_FILE = os.path.join(DATA_DIR, "run.log")
RESULT_FILE = os.path.join(DATA_DIR, "result.json")

SPORT_ID = "2"
SPORT_NAME = "羽毛球"
PLACE_TYPE_ID = "11"
IS_INDOOR = "YES"

# 场地分区：一次订单只能属于同一个分区。
# 7~10 号片区目前查不到任何场次（12-06、12-07 均返回空），暂时不参与轮换；
# 以后它放场了，把 LIVE_FIELDS 改回 FIELDS 即可。
FIELDS = [
    {"id": "1958839442372182016", "name": "1~6号羽毛球区"},
    {"id": "1958840490239344640", "name": "7~10号羽毛球区"},
]
LIVE_FIELDS = FIELDS[:1]

# 只订这个窗口内的场次；17:00 前和 22:00 后不动
WINDOW = ("18:00:00", "22:00:00")

# 服务端限制：同一个账号、同一个接口 5 秒内重复调用会返回 400「请勿连续操作」
SESSIONS_GAP = 5.6

EARLY_CHECK_AT = "17:30:00"
LATE_CHECK_AT = "17:58:00"
START_AT = "17:59:50"
STOP_AT = "18:10:00"

MAX_SESSIONS_DEFAULT = 3
MAX_BLOCK_TRIES = 12          # 一次挑连场时最多看多少个候选

# 失败和已试过的场次只屏蔽这么久：有人退订时，位置会回到池子里。
# 规格要求守到 18:10「等退订或补放」，永久屏蔽就做不到。
FAILED_TTL = 120.0
TRIED_TTL = 120.0

# 主循环间隔。原来是 0.05 秒，实测快照落地到请求发出差了 37 毫秒；
# 对手在 0.5 秒内能扫掉几个场次，这几十毫秒不该白送。
LOOP_TICK = 0.01

# 取服务端时间用于校正本机钟偏移（实测本机比服务端慢 2~3 秒，且会漂）
CLOCK_SYNC_URL = "http://zhcgm.swun.edu.cn/"
MAX_CLOCK_RTT = 0.5
_CLOCK_OFFSET = 0.0

FieldSnapshot = namedtuple("FieldSnapshot", "sessions at")

# 明确的“这个账号今晚不能再订”类拒绝，命中就整晚停用该账号
RETIRE_MARKERS = ("限制操作", "无卡不可预约", "账号被限制")

_log_lock = threading.Lock()


def now():
    return datetime.datetime.now()


def offset_from_date(date_header, local_epoch):
    """由响应头 Date 和本机时刻算出「服务端 - 本机」的秒数；解析失败返回 None。"""
    try:
        dt = email.utils.parsedate_to_datetime(date_header)
    except Exception:
        return None
    if dt is None:
        return None
    if dt.tzinfo is None:      # 没带时区的按 GMT 算，别落到本机时区上
        dt = dt.replace(tzinfo=datetime.timezone.utc)
    return dt.timestamp() - local_epoch


def median_offset(samples):
    """samples 是 [(偏移, 往返秒数)]；丢掉往返过慢的样本，取中间偏上的那个。
    首个请求常被 DNS 拖慢，那时算出的偏移会错好几秒（实测出现过 -2.7 和 +2.8 两说）。"""
    good = sorted(o for o, rtt in samples if rtt <= MAX_CLOCK_RTT)
    if not good:
        return 0.0
    return good[len(good) // 2]


def fetch_clock_offset(tries=3):
    """取几次响应头算时差；一次都没成功返回 None。"""
    samples = []
    for _ in range(tries):
        before = time.time()
        try:
            req = urllib.request.Request(CLOCK_SYNC_URL, method="HEAD")
            with urllib.request.urlopen(req, timeout=5) as r:
                header = r.headers.get("Date")
        except Exception:
            continue
        after = time.time()
        off = offset_from_date(header, (before + after) / 2)
        if off is not None:
            samples.append((off, after - before))
    if not samples:
        return None
    return median_offset(samples)


def sync_clock():
    """把本机与服务端的时差记下来，起止时刻按服务端时间对齐。"""
    global _CLOCK_OFFSET
    off = fetch_clock_offset()
    if off is None:
        log("取不到服务端时间，起止仍按本机时钟")
        off = 0.0
    _CLOCK_OFFSET = off
    log(f"本机时钟与服务端相差 {off:+.1f} 秒（正数＝本机慢），起止按服务端时间对齐")
    return off


def server_now():
    """按服务端时间算的此刻；只用于起止时刻和日期，日志仍用本机时间。"""
    return now() + datetime.timedelta(seconds=_CLOCK_OFFSET)


def log(msg):
    line = f"[{now().strftime('%H:%M:%S.%f')[:-3]}] {msg}"
    with _log_lock:
        print(line, flush=True)
        with open(LOG_FILE, "a", encoding="utf-8") as f:
            f.write(line + "\n")


def http(token, method, path, body=None, query=None, timeout=20):
    url = BASE + path
    if query:
        url += "?" + urllib.parse.urlencode(query)
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, method=method, headers={
        "Content-Type": "application/json",
        "X-UserToken": token,
        "token": token,
    })
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")
    except Exception as e:
        return 0, str(e)


def jload(raw):
    try:
        return json.loads(raw)
    except Exception:
        return None


def is_throttle(raw):
    return "请勿连续操作" in (raw or "")


def is_retire(raw):
    return any(m in (raw or "") for m in RETIRE_MARKERS)


def is_auth(status, raw):
    return status == 403 or "{403}" in (raw or "") or "需要用户登录" in (raw or "")


def is_transient(status, raw):
    if status == 0 or status >= 500:
        return True
    return status in (400, 429) and is_throttle(raw)


def target_date():
    return (server_now().date() + datetime.timedelta(days=1)).isoformat()


def midnight_ms(date_str):
    d = datetime.datetime.strptime(date_str, "%Y-%m-%d").replace(
        tzinfo=datetime.timezone(datetime.timedelta(hours=8)))
    return str(int(d.timestamp() * 1000))


def notify(title, msg):
    try:
        subprocess.run(["osascript", "-e",
                        f'display notification {json.dumps(msg, ensure_ascii=False)} with title {json.dumps(title, ensure_ascii=False)}'],
                       timeout=5)
    except Exception:
        pass


SHOTS_SCRIPT = os.path.join(HERE, "tools", "shots.py")


def run_shots():
    """抢完之后出订单截图（--shots）。

    截图工具在 tools/ 里，依赖 playwright；主脚本只用子进程调它，
    保持「只用标准库」。出图失败只记日志，不影响已经抢到的订单。
    """
    cmd = [sys.executable, SHOTS_SCRIPT]
    log("开始出订单截图")
    try:
        done = subprocess.run(cmd, capture_output=True, text=True, timeout=600)
    except Exception as e:
        log(f"出截图失败：{e}")
        return False
    for line in (done.stdout or "").strip().splitlines()[-5:]:
        log(f"  {line}")
    if done.returncode != 0:
        err = (done.stderr or "").strip().splitlines()
        log(f"出截图失败（退出码 {done.returncode}）：{err[-1] if err else ''}")
        return False
    log("订单截图已生成")
    return True


LOCK_FILE = os.path.join(SECRETS_DIR, "run.lock")

_lock_handle = None


def acquire_run_lock():
    """同一时间只允许一个抢场/查场进程使用这些账号。"""
    global _lock_handle
    if fcntl is None:
        return True
    f = open(LOCK_FILE, "w", encoding="utf-8")
    try:
        fcntl.flock(f, fcntl.LOCK_EX | fcntl.LOCK_NB)
    except OSError:
        f.close()
        return False
    f.write(str(os.getpid()))
    f.flush()
    _lock_handle = f
    return True


# ---------------------------------------------------------------- 账号

class Account:
    def __init__(self, name, token, file=None):
        self.name = name
        self.token = token
        self.file = file
        self.alive = True
        self.retired = False
        self.last_query = 0.0
        self.last_reserve = 0.0

    def ok(self):
        return self.alive and not self.retired

    def __repr__(self):
        return f"<{self.name}>"


def load_accounts():
    """token.txt 是本人；token-2.txt… 是事先排好的其他账号（都能核销）。"""
    names = ["token.txt"] + [f"token-{i}.txt" for i in range(2, 6)]
    accounts = []
    for i, fn in enumerate(names, 1):
        path = os.path.join(SECRETS_DIR, fn)
        if not os.path.exists(path):
            continue
        with open(path, encoding="utf-8") as f:
            tok = f.read().strip()
        if tok:
            accounts.append(Account(f"账号{i}", tok, fn))
    return accounts


def reload_tokens(accounts):
    """重新读 token 文件；有人重新登录后，下一次检查能看到新凭证。"""
    for acct in accounts:
        if not acct.file:
            continue
        try:
            with open(os.path.join(SECRETS_DIR, acct.file), encoding="utf-8") as f:
                tok = f.read().strip()
        except OSError:
            continue
        if tok and tok != acct.token:
            acct.token = tok
            log(f"[{acct.name}] 读到新的登录凭证")


# ---------------------------------------------------------------- 查场

def get_rule(acct):
    s, raw = http(acct.token, "GET", "/wechat-c/api/wechat/memberBookController/sessionsRuleList",
                  query={"soprtTypeId": SPORT_ID})
    if s != 200:
        log(f"[{acct.name}] rule HTTP {s}: {raw[:120]}")
        if is_auth(s, raw):
            return "AUTH"
        return None
    return jload(raw)


def fetch_sessions(acct, field, date_str):
    body = {
        "fieldId": field["id"],
        "isIndoor": IS_INDOOR,
        "placeTypeId": PLACE_TYPE_ID,
        "searchDate": date_str,
        "sportTypeId": SPORT_ID,
    }
    s, raw = http(acct.token, "POST", "/wechat-c/api/wechat/memberBookController/weChatSessionsList",
                  body=body)
    if s != 200:
        log(f"[{acct.name}] sessions[{field['name']}] HTTP {s}: {raw[:160]}")
        if is_auth(s, raw):
            return "AUTH"
        return None
    if not raw.strip():
        # 这个分区当天没有可查场次时，服务端返回 200 + 空 body
        return []
    d = jload(raw)
    if d is None or not isinstance(d, list):
        log(f"[{acct.name}] sessions[{field['name']}] non-list len={len(raw)}: {raw[:120]}")
        return None
    flat = flatten(d, field)
    return flat


def flatten(groups, field):
    out = []
    for g in groups or []:
        if isinstance(g, dict):
            g = [g]
        for x in g:
            x = dict(x)
            x["_field_id"] = field["id"]
            x["_field_name"] = field["name"]
            out.append(x)
    return out


def is_bookable(x):
    st = str(x.get("sessionsStatus") or "")
    if st in ("EXPIRED", "FULLY_BOOKED", "CLOSED", "NOT_OPENED"):
        return False
    try:
        return int(x.get("bookOrder") or 0) < int(x.get("maxOrders") or 1)
    except Exception:
        return False


def hhmm(t):
    try:
        h, m = t.split(":")[:2]
        return int(h) * 60 + int(m)
    except Exception:
        return 0


def in_window(x):
    t = x.get("openStartTime") or ""
    return WINDOW[0] <= t < WINDOW[1]


def is_assignable(x, date_str, booked, failed_ids):
    """单看这个场次，调度器愿不愿意把它放进某个连场。

    注意这不含「在途」和「连场已被试过」两条——那两条要看整组。
    日志要报的是调度器真正能挑出来的候选，所以走 bookable_by_field，不走这里。
    """
    if not is_bookable(x) or not in_window(x):
        return False
    if x["id"] in booked or x["id"] in failed_ids:
        return False
    if x.get("openDate") and x["openDate"] != date_str:
        return False
    return True


def block_key(block):
    """目标（2026-12-08 定）：总场次最多，不追求把五个账号凑到同一时段。

    所以「场次多」压倒一切。后三项只在场次数相同时挑风险低的，不是偏好：
      - 断档少：相邻时段常在放场时一起放出，一起被抢的概率低；
      - 开始早：本身没有收益，只为结果稳定、可复现；
      - 同一片场地多：跨场地连场还没实测过，同场更保险。
    """
    times = sorted(hhmm(x["openStartTime"]) for x in block)
    gaps = (times[-1] - times[0]) // 60 - (len(times) - 1)
    same = Counter(x.get("placeName") for x in block).most_common(1)[0][1]
    return (-len(block), gaps, times[0], -same)


def build_blocks(bookable, max_sessions, limit=MAX_BLOCK_TRIES):
    """时间不重叠、大小不等的连场，按时长 → 断档少 → 开始早 → 同场多排序。"""
    max_n = min(max_sessions, len({x["openStartTime"] for x in bookable}))
    blocks = []
    for n in range(max_n, 0, -1):
        for c in itertools.combinations(bookable, n):
            if len({x["openStartTime"] for x in c}) != n:
                continue
            blocks.append(list(c))
    blocks.sort(key=block_key)
    # 每个尺寸至少留一个候选，保证满额失败后还有 2 个、1 个的退路
    ordered, chosen = [], set()

    def take(block):
        ident = tuple(sorted(x["id"] for x in block))
        if ident in chosen:
            return
        chosen.add(ident)
        ordered.append(block)

    for size in range(max_n, 0, -1):
        for block in blocks:
            if len(block) == size:
                take(block)
                break
    for block in blocks:
        if len(ordered) >= limit:
            break
        take(block)
    return ordered[:limit]


def reserve_set(acct, block, max_sessions):
    block = sorted(block, key=lambda x: x["openStartTime"])
    first = block[0]
    body = {
        # number 是服务端规则里的“单次最多可选场次数”，前端原样传，不是本次选了几个
        "number": max_sessions,
        "orderUseDate": midnight_ms(first["openDate"]),
        "requestsList": [{"sessionsId": x["id"]} for x in block],
        "fieldName": first["_field_name"],
        "fieldId": first["_field_id"],
        "siteName": block[-1].get("placeName") or "",
        "sportTypeName": SPORT_NAME,
        "sportTypeId": SPORT_ID,
    }
    log(f"[{acct.name}] reserve body: " + json.dumps(body, ensure_ascii=False))
    s, raw = http(acct.token, "POST", "/business-service/orders/weChatSessionsReserve", body=body)
    log(f"[{acct.name}] reserve HTTP {s}: {raw[:400]}")
    return s, jload(raw), raw


def session_time_from_message(raw):
    """从「场次:19:0-20:0已约满」这类文案里取出 19:00。"""
    m = re.search(r"场次[:：]\s*(\d{1,2})[:：](\d{1,2})", raw or "")
    if not m:
        return None
    return f"{int(m.group(1)):02d}:{int(m.group(2)):02d}"


def describe_block(block):
    return " / ".join(
        f"{x['openStartTime'][:5]}-{x['openEndTime'][:5]} {x.get('placeName')}"
        for x in sorted(block, key=lambda y: y["openStartTime"]))


# ---------------------------------------------------------------- 共享状态

class ExpiringSet:
    """带过期时间的标记集合。过了 ttl 就当没标记过，让场次重新回到候选里。

    规格要求守到 18:10「等退订或补放」，永久屏蔽就做不到。
    """

    def __init__(self, ttl):
        self.ttl = ttl
        self._at = {}

    def add(self, key, at=None):
        self._at[key] = time.monotonic() if at is None else at

    def clear(self, key):
        self._at.pop(key, None)

    def __contains__(self, key):
        at = self._at.get(key)
        return at is not None and time.monotonic() - at < self.ttl

    def live(self):
        t = time.monotonic()
        return {k for k, at in self._at.items() if t - at < self.ttl}


class State:
    def __init__(self, accounts, date_str):
        self.lock = threading.RLock()
        self.accounts = accounts
        self.date = date_str
        self.field_sessions = {}  # field_id -> FieldSnapshot(sessions, at)
        self.booked = set()
        self.failed = ExpiringSet(FAILED_TTL)   # 服务端说已约满的场次
        self.tried = ExpiringSet(TRIED_TTL)     # 已经试过的连场
        self.orders = []
        self.inflight = {}      # 账号 -> 正在提交的那组连场
        self.query_inflight = 0 # 在途的查场线程数
        self.reason = None

    def alive(self):
        return [a for a in self.accounts if a.ok()]

    def has_inflight(self):
        return bool(self.inflight)

    def inflight_ids(self):
        return {x["id"] for block in self.inflight.values() for x in block}

    def retire(self, acct, why):
        with self.lock:
            if acct.retired:
                return
            acct.retired = True
        log(f"[{acct.name}] 今晚停用：{why}")
        notify("账号停用", f"{acct.name}：{why}")

    def drop_account(self, acct):
        """登录失效：移出轮换和换人名单。"""
        with self.lock:
            if not acct.alive:
                return
            acct.alive = False
        log(f"[{acct.name}] 登录态失效，移出轮换")
        notify("登录失效", f"{acct.name} 的登录已失效，已移出轮换")


# ---------------------------------------------------------------- 查场线程

def store_snapshot(state, field, flat, at=None):
    """写入查场结果；比已有的旧就丢弃，免得慢请求盖掉新数据。"""
    at = time.monotonic() if at is None else at
    with state.lock:
        cur = state.field_sessions.get(field["id"])
        if cur is not None and cur.at > at:
            return False
        state.field_sessions[field["id"]] = FieldSnapshot(flat, at)
    return True


def query_worker(state, acct, field, date_str):
    try:
        flat = fetch_sessions(acct, field, date_str)
        if flat == "AUTH":
            state.drop_account(acct)
            return
        if flat is None:
            return
        if not store_snapshot(state, field, flat):
            return
        bookable = [x for x in flat if is_bookable(x) and in_window(x)]
        # 报调度器真正能挑的候选，不是自己另算一套：两边口径不一致时，
        # 日志会显示「有可约却不下单」，2026-12-08 的 14 秒空窗就是这么误判出来的。
        with state.lock:
            assignable = bookable_by_field(state, date_str).get(field["id"], [])
        st = Counter(x.get("sessionsStatus") for x in flat)
        log(f"[{acct.name}] {field['name']}: {len(flat)} 个场次, 可约 {len(bookable)}, "
            f"可分配 {len(assignable)} {dict(st)}")
        if assignable:
            best = build_blocks(assignable, MAX_SESSIONS_DEFAULT, 1)
            if best:
                log(f"[{acct.name}] {field['name']} 最好连场: {describe_block(best[0])}")
    except Exception as e:
        log(f"[{acct.name}] 查场异常: {e}")
    finally:
        with state.lock:
            state.query_inflight -= 1


# ---------------------------------------------------------------- 下单

def bookable_by_field(state, date_str):
    """按分区分组，去掉在途、已订、已知不可用、窗口外和别的日期的场次。
    一单只能属于同一个分区，所以分组后再连场。"""
    groups = {}
    inflight = state.inflight_ids()
    failed = state.failed.live()
    for fid, snap in list(state.field_sessions.items()):
        for x in snap.sessions:
            if x["id"] in inflight:
                continue
            if not is_assignable(x, date_str, state.booked, failed):
                continue
            groups.setdefault(fid, {})[x["id"]] = x
    return {fid: list(items.values()) for fid, items in groups.items()}


def pick_block(state, date_str, max_sessions):
    candidates = []
    for items in bookable_by_field(state, date_str).values():
        candidates.extend(build_blocks(items, max_sessions, MAX_BLOCK_TRIES))
    candidates.sort(key=block_key)
    for c in candidates:
        ident = tuple(sorted(x["id"] for x in c))
        if ident in state.tried:
            continue
        return c
    return None


def refresh_field(state, field_id, date_str):
    """下单被拒后马上补看一眼这个分区，把已经没了的场次刷掉。"""
    field = next((f for f in FIELDS if f["id"] == field_id), None)
    if field is None:
        return
    with state.lock:
        t = time.monotonic()
        acct = next((a for a in state.alive()
                     if a not in state.inflight and t - a.last_query >= SESSIONS_GAP), None)
        if acct is None:
            return
        acct.last_query = t
        state.query_inflight += 1
    threading.Thread(target=query_worker, args=(state, acct, field, date_str), daemon=True).start()


def record_success(state, acct, block, d):
    block = sorted(block, key=lambda x: x["openStartTime"])
    order = {
        "orderId": d.get("orderId"),
        "count": len(block),
        "sessions": [
            {
                "time": x["openStartTime"][:5] + "-" + x["openEndTime"][:5],
                "place": x.get("placeName"),
                "sessionId": x["id"],
            }
            for x in block
        ],
        "start": block[0]["openStartTime"][:5],
        "end": block[-1]["openEndTime"][:5],
        "field": block[0]["_field_name"],
        "account": acct.name,
        "at": now().strftime("%H:%M:%S"),
    }
    with state.lock:
        state.orders.append(order)
        for x in block:
            state.booked.add(x["id"])
    save_result(state)
    log(f"[{acct.name}] 下单成功 {describe_block(block)} 订单 {d.get('orderId')}")
    notify(
        "抢场成功",
        f"{acct.name}｜{order['start']}-{order['end']}｜{describe_block(block)}｜订单 {order['orderId']}",
    )


def save_result(state):
    with state.lock:
        orders = list(state.orders)
        last = orders[-1] if orders else {}
        obj = {
            "ok": bool(orders),
            "date": state.date,
            "orders": orders,
            "totalSessions": sum(o["count"] for o in orders),
            "finishedAt": now().strftime("%Y-%m-%d %H:%M:%S"),
            "reason": state.reason,
            # 兼容旧读法：顶层保留最后一单
            "orderId": last.get("orderId"),
            "count": last.get("count"),
            "sessions": last.get("sessions"),
            "start": last.get("start"),
            "end": last.get("end"),
        }
        # 并行下单时多个线程会同时成功，写文件也放在锁内，避免互相覆盖
        with open(RESULT_FILE, "w", encoding="utf-8") as f:
            json.dump(obj, f, ensure_ascii=False, indent=2)


def order_worker(state, acct, block, max_sessions, date_str):
    try:
        # 预校验接口也是 5 秒一次，连场里每个场次都校验在放场瞬间来不及；
        # 直接提交，服务端会原子校验整单，失败再换下一组。
        acct.last_reserve = time.monotonic()
        s, d, raw = reserve_set(acct, block, max_sessions)
        if isinstance(d, dict) and str(d.get("code")) == "200" and d.get("orderId"):
            record_success(state, acct, block, d)
            return

        ident = tuple(sorted(x["id"] for x in block))
        if is_throttle(raw):
            log(f"[{acct.name}] 被「请勿连续操作」拦住，本轮不再提交")
            return
        if is_retire(raw):
            state.retire(acct, "服务端拒绝：不能继续预约")
            return
        if is_auth(s, raw):
            state.drop_account(acct)
            return
        if is_transient(s, raw):
            log(f"[{acct.name}] 下单遇到临时错误，下次同一账号再试")
            return
        with state.lock:
            state.tried.add(ident)
            gone = session_time_from_message(raw)
            for x in block:
                if gone is None or (x.get("openStartTime") or "").startswith(gone):
                    state.failed.add(x["id"])
        msg = (d or {}).get("msg") if isinstance(d, dict) else raw[:80]
        log(f"[{acct.name}] 下单失败：{msg}；丢掉这组，等自己的 {SESSIONS_GAP} 秒")
        refresh_field(state, block[0]["_field_id"], date_str)
    except Exception as e:
        log(f"[{acct.name}] 下单异常: {e}")
    finally:
        with state.lock:
            state.inflight.pop(acct, None)


def assign_orders(state, max_sessions, date_str):
    """按账号顺序，给每个空闲账号分一组互不重叠的连场，并行提交。"""
    with state.lock:
        for acct in state.accounts:
            if not acct.ok() or acct in state.inflight:
                continue
            if time.monotonic() - acct.last_reserve < SESSIONS_GAP:
                continue
            block = pick_block(state, date_str, max_sessions)
            if not block:
                break
            state.inflight[acct] = block
            threading.Thread(target=order_worker,
                             args=(state, acct, block, max_sessions, date_str), daemon=True).start()


# ---------------------------------------------------------------- 轮换调度

def tick_target(alive, idx):
    """第 idx 拍由谁查、查哪个分区：账号按固定顺序轮，分区逐拍交替。"""
    return alive[idx % len(alive)], LIVE_FIELDS[idx % len(LIVE_FIELDS)]


def schedule_tick(state, idx, date_str):
    with state.lock:
        alive = state.alive()
        if not alive:
            return
        acct, field = tick_target(alive, idx)
        t = time.monotonic()
        if acct in state.inflight:
            return
        if t - acct.last_query < SESSIONS_GAP:
            return
        acct.last_query = t
        state.query_inflight += 1
    threading.Thread(target=query_worker, args=(state, acct, field, date_str), daemon=True).start()


# ---------------------------------------------------------------- 主流程

def check_logins(accounts):
    """逐个账号验证登录；返回 (可用数量, 第一份规则)。

    「请勿连续操作」和网络出错都不是登录失效，但也不能算验过：
    隔一个下单间隔重试一次，仍拿不到结果就报「未确认」。
    这类账号不判死（凭证多半还是好的），只是不能声称验证通过。
    """
    alive = []
    dead = []
    unverified = []
    first_rule = None
    for acct in accounts:
        r = get_rule(acct)
        if r is None:                    # 被限流或网络出错，隔一个间隔再试
            time.sleep(SESSIONS_GAP)
            r = get_rule(acct)
        if r == "AUTH":
            acct.alive = False
            dead.append(acct.name)
        else:
            if not acct.retired:
                acct.alive = True
            alive.append(acct.name)
            if r is None:
                unverified.append(acct.name)
            elif first_rule is None and isinstance(r, dict):
                first_rule = r
        time.sleep(0.2)

    if dead:
        log("登录检查：失效 " + ", ".join(dead)
            + (f"；未确认 {', '.join(unverified)}" if unverified else ""))
        notify("登录检查", f"失效：{', '.join(dead)}；继续使用 {len(alive)} 个账号")
    elif unverified:
        log("登录检查：未确认 " + ", ".join(unverified) + "（被限流或网络出错，凭证多半没问题）")
    else:
        log("登录检查：全部可用")
    return len(alive), first_rule


def load_existing(state):
    """把已经成功的场次读进来，避免重跑时重复订（不因此中止整晚）。"""
    try:
        with open(RESULT_FILE, encoding="utf-8") as f:
            d = json.load(f)
    except Exception:
        return
    if d.get("date") != state.date:
        return
    orders = d.get("orders") or []
    if not orders and d.get("orderId"):
        orders = [{"orderId": d.get("orderId"), "sessions": d.get("sessions") or [],
                   "start": d.get("start"), "end": d.get("end"),
                   "count": d.get("count") or len(d.get("sessions") or [])}]
    with state.lock:
        state.orders = orders
        for o in orders:
            for x in o.get("sessions") or []:
                if x.get("sessionId"):
                    state.booked.add(x["sessionId"])
    if state.booked:
        log(f"已有 {len(orders)} 单、{len(state.booked)} 个场次在账上，今晚继续订剩下的")


def rule_max_sessions(rule):
    try:
        return int((rule or {}).get("number") or MAX_SESSIONS_DEFAULT)
    except Exception:
        return MAX_SESSIONS_DEFAULT


def query_only(accounts, date_str):
    acct = accounts[0]
    rule = get_rule(acct)
    max_sessions = rule_max_sessions(rule)
    for field in LIVE_FIELDS:
        flat = fetch_sessions(acct, field, date_str)
        if isinstance(flat, list):
            bookable = [x for x in flat if is_bookable(x) and in_window(x)]
            assignable = [x for x in bookable if is_assignable(x, date_str, set(), set())]
            log(f"{field['name']}: {len(flat)} 个场次，可约 {len(bookable)}，"
                f"可分配 {len(assignable)}")
            for x in sorted(assignable, key=lambda y: y["openStartTime"])[:20]:
                log(f"  {x['openStartTime']}-{x['openEndTime']} {x.get('placeName')} {x.get('sessionsStatus')} id={x['id']}")
            for i, c in enumerate(build_blocks(assignable, max_sessions, 3), 1):
                log(f"  连场{i}: {describe_block(c)}")
        time.sleep(SESSIONS_GAP)


def at_today(hhmmss):
    """服务端时间里的今天某点，换算成本机时刻返回，好和 now() 直接比。
    本机慢 3 秒时，服务端的 18:00 对应本机的 17:59:57。"""
    target = datetime.datetime.combine(server_now().date(),
                                       datetime.datetime.strptime(hhmmss, "%H:%M:%S").time())
    return target - datetime.timedelta(seconds=_CLOCK_OFFSET)


def wait_until(when, msg):
    if now() < when:
        log(f"{msg}，sleep {(when - now()).total_seconds():.1f}s")
        time.sleep((when - now()).total_seconds())


def live_run(accounts, date_str, shots=False):
    early_check_at = at_today(EARLY_CHECK_AT)
    late_check_at = at_today(LATE_CHECK_AT)

    if now() < early_check_at:
        wait_until(early_check_at, "等到 17:30 做第一次登录检查")
        log("17:30 登录预检")
        reload_tokens(accounts)
        check_logins(accounts)

    wait_until(late_check_at, "等到 17:58 再检查一次登录")
    reload_tokens(accounts)
    n_alive, rule = check_logins(accounts)
    if n_alive == 0:
        log("所有账号登录都失效，今晚不抢")
        notify("抢场未启动", "所有账号登录都失效，请重新登录")
        return

    # 距启动可能已经过了半小时，钟会漂；放场前重校一次再定起止时刻
    sync_clock()
    start_at = at_today(START_AT)
    stop_at = at_today(STOP_AT)

    state = State(accounts, date_str)
    load_existing(state)

    max_sessions = rule_max_sessions(rule)
    log(f"可轮换账号 {len(state.alive())} 个，单次最多 {max_sessions} 个场次")

    if now() < start_at:
        wait = (start_at - now()).total_seconds()
        log(f"等待放场时刻，sleep {wait:.1f}s")
        time.sleep(wait)

    run_loop(state, date_str, max_sessions, stop_at)

    if shots:
        if state.orders:
            run_shots()
        else:
            log("没有订单，跳过截图")


def run_loop(state, date_str, max_sessions, stop_at):
    tick_idx = 0
    next_tick = time.monotonic()

    while True:
        t = time.monotonic()
        wall = now()

        if t >= next_tick and wall < stop_at:
            alive_n = len(state.alive())
            interval = SESSIONS_GAP / max(1, alive_n)
            schedule_tick(state, tick_idx, date_str)
            tick_idx += 1
            next_tick += interval
            if next_tick < t - interval:
                next_tick = t + interval

        if wall < stop_at:
            assign_orders(state, max_sessions, date_str)

        if not state.alive():
            state.reason = "所有账号都不能再订"
            break
        if wall >= stop_at and not state.has_inflight():
            state.reason = "到点停止"
            break
        time.sleep(LOOP_TICK)

    # 18:10 已经发出去的订单，等它们落地
    while state.has_inflight():
        time.sleep(0.2)

    state.reason = state.reason or "结束"
    save_result(state)
    total = sum(o["count"] for o in state.orders)
    log(f"=== {state.reason}：{len(state.orders)} 单 / {total} 个场次 ===")
    if state.orders:
        notify("抢场结束", f"{len(state.orders)} 单，{total} 个场次。{state.reason}")
    else:
        notify("抢场结束", f"没抢到。{state.reason}")


def main():
    live = "--live" in sys.argv
    query = "--query" in sys.argv
    check = "--check" in sys.argv
    force = "--force" in sys.argv
    shots = "--shots" in sys.argv
    # 只有真要按点跑的模式才校时；--check 和 dry-run 不必为此多等
    if live or query:
        sync_clock()
    date_str = target_date()
    for i, a in enumerate(sys.argv):
        if a == "--date" and i + 1 < len(sys.argv):
            date_str = sys.argv[i + 1]
    log(f"=== start live={live} query={query} check={check} shots={shots} target={date_str} ===")

    accounts = load_accounts()
    if not accounts:
        log("没有找到任何 token 文件（work/booking/secrets/token.txt 等）")
        return

    if not check and not query and not live:
        log("dry-run：未加 --live，不提交预约。账号数 %d" % len(accounts))
        log("轮换间隔 %.2fs（%d 个账号）" % (SESSIONS_GAP / len(accounts), len(accounts)))
        return

    if not acquire_run_lock():
        log("已有抢场进程在运行，本次不启动")
        return

    if check:
        check_logins(accounts)
        return

    if query:
        query_only(accounts, date_str)
        return

    if force:
        log("--force：忽略已有结果，从头订")
        try:
            os.remove(RESULT_FILE)
        except FileNotFoundError:
            pass

    live_run(accounts, date_str, shots=shots)


if __name__ == "__main__":
    main()
