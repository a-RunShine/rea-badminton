#!/usr/bin/env python3
# 构造数据验证连场排序、池过滤、轮换排班和并行分配；不连真实接口。
import datetime
import json
import os
import tempfile
import time
import unittest
from unittest import mock

import grab


def S(h, place="01号羽毛球场地", sid=None, status="AVAILABLE"):
    hh = f"{h:02d}:00:00"
    return {
        "id": sid or f"{h}-{place}",
        "openDate": "2026-12-08",
        "openStartTime": hh,
        "openEndTime": f"{h + 1:02d}:00:00",
        "placeName": place,
        "sessionsStatus": status,
        "bookOrder": 0,
        "maxOrders": 1,
        "_field_id": grab.FIELDS[0]["id"],
        "_field_name": grab.FIELDS[0]["name"],
    }


class BlockTest(unittest.TestCase):
    def test_longest_block_first(self):
        bookable = [x for x in [S(18), S(19), S(20), S(21), S(17, status="FULLY_BOOKED")]
                    if grab.is_bookable(x) and grab.in_window(x)]
        blocks = grab.build_blocks(bookable, 3, 50)
        self.assertEqual([len(c) for c in blocks[:1]], [3])
        self.assertEqual(sorted(x["openStartTime"][:2] for x in blocks[0]), ["18", "19", "20"])

    def test_two_session_prefers_no_gap_then_earlier(self):
        bookable = [S(18), S(19), S(20), S(21)]
        blocks = grab.build_blocks(bookable, 2, 50)
        first = sorted(x["openStartTime"][:2] for x in blocks[0])
        self.assertEqual(first, ["18", "19"])

        # 18-20（断档1）应该排在 19-20（无断档）之后
        idx_1920 = next(i for i, c in enumerate(blocks)
                        if sorted(x["openStartTime"][:2] for x in c) == ["19", "20"])
        idx_1820 = next(i for i, c in enumerate(blocks)
                        if sorted(x["openStartTime"][:2] for x in c) == ["18", "20"])
        self.assertLess(idx_1920, idx_1820)

    def test_same_hour_two_courts_not_in_one_block(self):
        bookable = [S(18, "01号羽毛球场地", "a"), S(18, "02号羽毛球场地", "b")]
        blocks = grab.build_blocks(bookable, 3, 50)
        self.assertTrue(all(len({x["openStartTime"] for x in c}) == len(c) for c in blocks))

    def test_window_only_18_to_22(self):
        bookable = [S(17), S(18), S(21), S(22)]
        inside = [x for x in bookable if grab.in_window(x)]
        self.assertEqual(sorted(x["openStartTime"][:2] for x in inside), ["18", "21"])


class PoolTest(unittest.TestCase):
    def setUp(self):
        self.state = grab.State([], "2026-12-08")
        self.state.field_sessions[grab.FIELDS[0]["id"]] = grab.FieldSnapshot(
            [S(18, sid="x1"), S(19, sid="x2"), S(17, sid="x3")], time.monotonic())

    def test_excludes_booked_failed_and_out_of_window(self):
        fid = grab.FIELDS[0]["id"]
        self.state.booked.add("x1")
        groups = grab.bookable_by_field(self.state, "2026-12-08")
        self.assertEqual({x["id"] for x in groups[fid]}, {"x2"})

        self.state.failed.add("x2")
        self.assertEqual(grab.bookable_by_field(self.state, "2026-12-08"), {})

        self.state.failed.clear("x2")
        self.state.inflight = {"dummy": [S(19, sid="x2")]}
        self.assertEqual(grab.bookable_by_field(self.state, "2026-12-08"), {})

    def test_two_fields_never_mix_in_one_order(self):
        self.state.field_sessions[grab.FIELDS[1]["id"]] = grab.FieldSnapshot(
            [S(19, sid="y1")], time.monotonic())
        block = grab.pick_block(self.state, "2026-12-08", 3)
        self.assertEqual(len({x["_field_id"] for x in block}), 1)

    def test_pick_block_skips_tried(self):
        block = grab.pick_block(self.state, "2026-12-08", 3)
        self.assertEqual(sorted(x["id"] for x in block), ["x1", "x2"])
        self.state.tried.add(tuple(sorted(x["id"] for x in block)))
        # 两场连场试过之后，退到单场，而不是重复同一组
        fallback = grab.pick_block(self.state, "2026-12-08", 3)
        self.assertEqual(len(fallback), 1)


class ExpiringSetTest(unittest.TestCase):
    def test_membership_expires(self):
        marks = grab.ExpiringSet(10)
        marks.add("a")
        self.assertIn("a", marks)

        marks.add("b", at=time.monotonic() - 11)
        self.assertNotIn("b", marks)
        self.assertEqual(marks.live(), {"a"})

    def test_clear_removes_the_mark(self):
        marks = grab.ExpiringSet(10)
        marks.add("a")
        marks.clear("a")
        self.assertNotIn("a", marks)


class ExpiryTest(unittest.TestCase):
    """失败和已试过的场次不该整晚屏蔽：有人退订时要能重新抢。"""

    def setUp(self):
        self.state = grab.State([], "2026-12-08")
        self.state.field_sessions[grab.FIELDS[0]["id"]] = grab.FieldSnapshot(
            [S(18, sid="x1")], time.monotonic())

    def test_failed_session_comes_back_after_ttl(self):
        self.state.failed.add("x1")
        self.assertEqual(grab.bookable_by_field(self.state, "2026-12-08"), {})

        # 把标记时刻推到 TTL 之前
        self.state.failed.add("x1", at=time.monotonic() - grab.FAILED_TTL - 1)
        groups = grab.bookable_by_field(self.state, "2026-12-08")
        self.assertEqual({x["id"] for x in groups[grab.FIELDS[0]["id"]]}, {"x1"})

    def test_tried_block_comes_back_after_ttl(self):
        block = grab.pick_block(self.state, "2026-12-08", 3)
        ident = tuple(sorted(x["id"] for x in block))
        self.state.tried.add(ident)
        self.assertIsNone(grab.pick_block(self.state, "2026-12-08", 3))

        self.state.tried.add(ident, at=time.monotonic() - grab.TRIED_TTL - 1)
        self.assertIsNotNone(grab.pick_block(self.state, "2026-12-08", 3))


class SnapshotOrderTest(unittest.TestCase):
    """慢请求返回的旧快照不能盖掉新的。"""

    def setUp(self):
        self.state = grab.State([], "2026-12-08")

    def test_older_snapshot_is_dropped(self):
        field = grab.FIELDS[0]
        fresh = [S(18, sid="new")]
        stale = [S(19, sid="old")]

        self.assertTrue(grab.store_snapshot(self.state, field, fresh, at=10.0))
        self.assertFalse(grab.store_snapshot(self.state, field, stale, at=5.0))
        self.assertEqual([x["id"] for x in self.state.field_sessions[field["id"]].sessions],
                         ["new"])

    def test_newer_snapshot_wins(self):
        field = grab.FIELDS[0]
        self.assertTrue(grab.store_snapshot(self.state, field, [S(18, sid="old")], at=5.0))
        self.assertTrue(grab.store_snapshot(self.state, field, [S(19, sid="new")], at=10.0))
        self.assertEqual([x["id"] for x in self.state.field_sessions[field["id"]].sessions],
                         ["new"])


class AssignableTest(unittest.TestCase):
    """单个场次能不能进候选：日期、已订、已失败都要滤掉。"""

    def test_other_date_is_not_usable(self):
        other = S(18, sid="other-date")
        other["openDate"] = "2026-12-10"
        self.assertTrue(grab.is_bookable(other) and grab.in_window(other))
        self.assertFalse(grab.is_assignable(other, "2026-12-08", set(), set()))

    def test_booked_and_failed_are_not_usable(self):
        x = S(18, sid="x1")
        self.assertTrue(grab.is_assignable(x, "2026-12-08", set(), set()))
        self.assertFalse(grab.is_assignable(x, "2026-12-08", {"x1"}, set()))
        self.assertFalse(grab.is_assignable(x, "2026-12-08", set(), {"x1"}))


class LogCountTest(unittest.TestCase):
    """日志里报的「可分配」必须等于调度器此刻真能挑的候选数。

    之前只在评论里声称「口径一致」，实际没有任何测试比对这两个数。
    """

    def test_reported_count_matches_scheduler_candidates(self):
        field = grab.FIELDS[0]
        acct = grab.Account("账号1", "t1")
        state = grab.State([acct], "2026-12-08")
        state.booked.add("x1")          # 今晚已订
        site = FakeSite([S(18, sid="x1"), S(19, sid="x2"), S(17, sid="x3")])

        with mock.patch.object(grab, "http", site), \
             mock.patch.object(grab, "log") as lg:
            grab.query_worker(state, acct, field, "2026-12-08")

        expected = len(grab.bookable_by_field(state, "2026-12-08")[field["id"]])
        self.assertEqual(expected, 1)   # 只剩 19:00 可分配；18:00 已订，17:00 窗口外
        lines = [c.args[0] for c in lg.call_args_list if "可分配" in c.args[0]]
        self.assertEqual(len(lines), 1)
        self.assertIn(f"可分配 {expected}", lines[0])


class LoginCheckTest(unittest.TestCase):
    """登录预检不能把「被限流」当成「验过了」。

    2026-12-08 实测：连着查几个账号时，有的会返回「请勿连续操作」。
    旧写法把它算进「可用」，于是「全部可用」可能一个都没真验到。
    """

    def test_throttled_check_is_retried(self):
        accts = [grab.Account("账号1", "t1")]
        with mock.patch.object(grab, "get_rule", side_effect=[None, {"number": 3}]), \
             mock.patch("time.sleep"), \
             mock.patch.object(grab, "log") as lg:
            n, rule = grab.check_logins(accts)
        self.assertEqual(n, 1)
        self.assertEqual(rule, {"number": 3})
        self.assertTrue(accts[0].alive)
        self.assertNotIn("未确认", " ".join(str(c.args[0]) for c in lg.call_args_list))

    def test_still_unverified_is_reported(self):
        accts = [grab.Account("账号1", "t1")]
        with mock.patch.object(grab, "get_rule", return_value=None), \
             mock.patch("time.sleep"), \
             mock.patch.object(grab, "log") as lg:
            n, rule = grab.check_logins(accts)
        self.assertEqual(n, 1)          # 不因此判死，仍留在轮换里
        self.assertIsNone(rule)
        text = " ".join(str(c.args[0]) for c in lg.call_args_list)
        self.assertIn("未确认", text)

    def test_auth_failure_still_marks_dead(self):
        accts = [grab.Account("账号1", "t1")]
        with mock.patch.object(grab, "get_rule", return_value="AUTH"), \
             mock.patch("time.sleep"), \
             mock.patch.object(grab, "log"), \
             mock.patch.object(grab, "notify"):
            n, _ = grab.check_logins(accts)
        self.assertEqual(n, 0)
        self.assertFalse(accts[0].alive)


class ShotsTest(unittest.TestCase):
    """--shots：抢完之后顺带出订单截图。

    截图依赖 playwright，是 tools/ 里的事，主脚本只用子进程调它。
    出图失败不能影响已经抢到的订单。
    """

    def test_runs_the_shots_tool(self):
        done = mock.Mock(returncode=0, stdout="日期：2026-12-09，10 单\n", stderr="")
        with mock.patch.object(grab.subprocess, "run", return_value=done) as run:
            self.assertTrue(grab.run_shots())
        cmd = run.call_args.args[0]
        self.assertEqual(cmd[-1], grab.SHOTS_SCRIPT)

    def test_tool_failure_is_reported_not_raised(self):
        done = mock.Mock(returncode=2, stdout="", stderr="没有凭证\n")
        with mock.patch.object(grab.subprocess, "run", return_value=done), \
             mock.patch.object(grab, "log"):
            self.assertFalse(grab.run_shots())

    def test_missing_interpreter_is_reported_not_raised(self):
        with mock.patch.object(grab.subprocess, "run", side_effect=OSError("no python")), \
             mock.patch.object(grab, "log"):
            self.assertFalse(grab.run_shots())


class ClockTest(unittest.TestCase):
    """本机钟比服务端慢时，起止时刻要按服务端时间算。"""

    @staticmethod
    def _epoch(y, mo, d, h, mi, s):
        return datetime.datetime(y, mo, d, h, mi, s,
                                 tzinfo=datetime.timezone(datetime.timedelta(hours=8))).timestamp()

    def test_offset_is_server_minus_local(self):
        local = self._epoch(2026, 12, 8, 18, 33, 21)
        off = grab.offset_from_date("Tue, 08 Dec 2026 10:33:25 GMT", local)
        self.assertAlmostEqual(off, 4.0, places=3)

    def test_unparsable_header_gives_none(self):
        self.assertIsNone(grab.offset_from_date("not a date", 0.0))

    def test_median_offset_drops_slow_samples(self):
        # 首个请求常被 DNS 拖慢，往返越久算出的偏移越离谱，单独丢掉；
        # 剩下两个快样本取偏上的那个（2.8），不把慢样本的 -2.5 拉进来
        self.assertAlmostEqual(
            grab.median_offset([(2.6, 0.02), (-2.5, 3.0), (2.8, 0.03)]), 2.8)

    def test_all_samples_slow_falls_back_to_zero(self):
        self.assertEqual(grab.median_offset([(9.0, 3.0)]), 0.0)

    def test_server_now_applies_the_offset(self):
        with mock.patch.object(grab, "_CLOCK_OFFSET", 4.0):
            delta = grab.server_now() - grab.now()
        self.assertAlmostEqual(delta.total_seconds(), 4.0, places=1)


class RotationTest(unittest.TestCase):
    def test_five_accounts_rotate_on_the_only_live_field(self):
        alive = [grab.Account(f"账号{i}", f"t{i}") for i in range(1, 6)]
        ticks = [grab.tick_target(alive, i) for i in range(10)]
        self.assertEqual([a.name for a, _ in ticks],
                         ["账号1", "账号2", "账号3", "账号4", "账号5",
                          "账号1", "账号2", "账号3", "账号4", "账号5"])
        self.assertTrue(all(f is grab.LIVE_FIELDS[0] for _, f in ticks))

    def test_two_accounts_also_use_the_only_live_field(self):
        alive = [grab.Account(f"账号{i}", f"t{i}") for i in range(1, 3)]
        ticks = [grab.tick_target(alive, i) for i in range(6)]
        self.assertTrue(all(f is grab.LIVE_FIELDS[0] for _, f in ticks))

    def test_tick_skips_account_inside_its_own_gap(self):
        acct = grab.Account("账号1", "t1")
        state = grab.State([acct], "2026-12-08")
        acct.last_query = time.monotonic()
        with mock.patch.object(grab, "query_worker", lambda *a: None):
            grab.schedule_tick(state, 0, "2026-12-08")
        self.assertEqual(state.query_inflight, 0)

        acct.last_query = time.monotonic() - grab.SESSIONS_GAP - 1
        with mock.patch.object(grab, "query_worker", lambda *a: None):
            grab.schedule_tick(state, 0, "2026-12-08")
        self.assertEqual(state.query_inflight, 1)


class FakeSite:
    """最小的假服务端：只认查场、下单两个路径；可以按账号让下单失败或临时出错。"""

    def __init__(self, sessions, fail_tokens=None, delay=0.0, transient_tokens=None):
        self.sessions = list(sessions)
        self.fail_tokens = dict(fail_tokens or {})
        self.transient_tokens = dict(transient_tokens or {})
        self.delay = delay

    def __call__(self, token, method, path, body=None, query=None, timeout=20):
        if path.endswith("sessionsRuleList"):
            return 200, json.dumps({"number": 3})
        if path.endswith("weChatSessionsList"):
            rows = [[x] for x in self.sessions]
            return 200, json.dumps(rows, ensure_ascii=False)
        if path.endswith("weChatSessionsReserve"):
            if self.delay:
                time.sleep(self.delay)
            if self.transient_tokens.get(token, 0) > 0:
                self.transient_tokens[token] -= 1
                return 500, "server error"
            msg = self.fail_tokens.pop(token, None)
            if msg:
                return 200, json.dumps({"code": 201, "msg": msg, "orderId": None}, ensure_ascii=False)
            ids = [r["sessionsId"] for r in body["requestsList"]]
            return 200, json.dumps({"code": 200, "msg": None, "orderId": "o-" + "-".join(ids)})
        raise AssertionError(f"unexpected path {path}")


def courts(count, hours=(18, 19)):
    return [S(h, f"{c}号羽毛球场地", sid=f"c{c}-{h}") for c in range(1, count + 1) for h in hours]


class LoopTest(unittest.TestCase):
    def run_sim(self, sessions, accounts=5, fail_tokens=None, seconds=1.5, gap=5.6,
                delay=0.0, transient=None):
        site = FakeSite(sessions, fail_tokens, delay=delay, transient_tokens=transient)
        accts = [grab.Account(f"账号{i}", f"t{i}") for i in range(1, accounts + 1)]
        state = grab.State(accts, "2026-12-08")
        stop_at = grab.now() + datetime.timedelta(seconds=seconds)
        with tempfile.TemporaryDirectory() as tmp:
            with mock.patch.object(grab, "http", site), \
                 mock.patch.object(grab, "SESSIONS_GAP", gap), \
                 mock.patch.object(grab, "notify", lambda *a, **k: None), \
                 mock.patch.object(grab, "RESULT_FILE", os.path.join(tmp, "result.json")), \
                 mock.patch.object(grab, "LOG_FILE", os.path.join(tmp, "run.log")):
                grab.run_loop(state, "2026-12-08", 3, stop_at)
            with open(os.path.join(tmp, "result.json"), encoding="utf-8") as f:
                saved = json.load(f)
        return state, saved

    def test_five_accounts_take_disjoint_blocks_in_one_round(self):
        state, saved = self.run_sim(courts(5))
        self.assertEqual(len(state.orders), 5)
        self.assertEqual({o["account"] for o in state.orders},
                         {f"账号{i}" for i in range(1, 6)})
        ids = [s["sessionId"] for o in state.orders for s in o["sessions"]]
        self.assertEqual(len(ids), len(set(ids)))
        self.assertEqual(saved["totalSessions"], 10)

    def test_takes_the_big_block_instead_of_filling_one_hour(self):
        # 目标 B：总场次最多，不追求同一时段凑场地。
        # 18 点、19 点各只有 1 块场地，20 点有 6 块；应该拿「18+19+20 同一片场地」
        # 的三场连场，而不是全挤到 20 点。
        sessions = ([S(18, "01号羽毛球场地", sid="c1-18"),
                     S(19, "01号羽毛球场地", sid="c1-19")]
                    + [S(20, f"{c}号羽毛球场地", sid=f"c{c}-20") for c in range(1, 7)])
        state, _ = self.run_sim(sessions, accounts=1, seconds=0.6)
        self.assertEqual(len(state.orders), 1)
        self.assertEqual(state.orders[0]["count"], 3)
        self.assertEqual(sorted(s["time"][:2] for s in state.orders[0]["sessions"]),
                         ["18", "19", "20"])

    def test_fewer_blocks_than_accounts(self):
        state, _ = self.run_sim(courts(3))
        self.assertEqual(len(state.orders), 3)
        self.assertEqual({o["account"] for o in state.orders}, {"账号1", "账号2", "账号3"})

    def test_throttled_account_sits_out_the_round(self):
        state, _ = self.run_sim(courts(5), fail_tokens={"t1": "请勿连续操作,5秒后重试"})
        self.assertEqual(len(state.orders), 4)
        self.assertEqual({o["account"] for o in state.orders},
                         {"账号2", "账号3", "账号4", "账号5"})

    def test_restricted_account_is_retired_for_the_night(self):
        state, _ = self.run_sim(courts(5), fail_tokens={"t1": "您的账号被限制操作，请联系场馆服务人员"})
        self.assertTrue(state.accounts[0].retired)
        self.assertEqual(len(state.orders), 4)
        self.assertNotIn("账号1", {o["account"] for o in state.orders})

    def test_failed_attempt_marks_the_session_and_next_round_continues(self):
        # 账号1 的 3 场连场因 19:00 被抢走而失败；标掉 19:00 后，下一轮用 18:00+20:00 订成
        state, _ = self.run_sim([S(18, sid="a1"), S(19, sid="a2"), S(20, sid="a3")],
                                accounts=1, fail_tokens={"t1": "场次:19:0-20:0已约满，请刷新!"},
                                seconds=1.5, gap=0.2)
        self.assertEqual(len(state.orders), 1)
        times = sorted(s["time"][:2] for s in state.orders[0]["sessions"])
        self.assertEqual(times, ["18", "20"])

    def test_account_waits_its_own_cooldown_before_next_order(self):
        acct = grab.Account("账号1", "t1")
        state = grab.State([acct], "2026-12-08")
        state.field_sessions[grab.LIVE_FIELDS[0]["id"]] = grab.FieldSnapshot(
            [S(18, sid="a1")], time.monotonic())
        acct.last_reserve = time.monotonic()
        with mock.patch.object(grab, "order_worker", lambda *a: None):
            grab.assign_orders(state, 3, "2026-12-08")
            self.assertFalse(state.has_inflight())

            acct.last_reserve = time.monotonic() - grab.SESSIONS_GAP - 1
            grab.assign_orders(state, 3, "2026-12-08")
            self.assertTrue(state.has_inflight())

    def test_stop_waits_for_the_order_already_sent(self):
        # 订单还在提交时到了 18:10：要等它出结果，不能直接丢
        state, _ = self.run_sim([S(18, sid="a1")], accounts=1, seconds=0.2, delay=0.6)
        self.assertEqual(len(state.orders), 1)
        self.assertEqual(state.reason, "到点停止")

    def test_transient_error_retries_the_same_account(self):
        state, _ = self.run_sim([S(18, sid="a1")], accounts=1, transient={"t1": 1},
                                seconds=1.5, gap=0.2)
        self.assertEqual(len(state.orders), 1)
        self.assertEqual(state.orders[0]["account"], "账号1")

    def test_dead_login_drops_that_account(self):
        site = FakeSite(courts(1, hours=(18,)))

        def flaky(token, method, path, body=None, query=None, timeout=20):
            if token == "t1":
                return 400, json.dumps({"message": "{403}当前请求需要用户登录"})
            return site(token, method, path, body, query, timeout)

        accts = [grab.Account("账号1", "t1"), grab.Account("账号2", "t2")]
        state = grab.State(accts, "2026-12-08")
        stop_at = grab.now() + datetime.timedelta(seconds=4)
        with tempfile.TemporaryDirectory() as tmp:
            with mock.patch.object(grab, "http", flaky), \
                 mock.patch.object(grab, "notify", lambda *a, **k: None), \
                 mock.patch.object(grab, "RESULT_FILE", os.path.join(tmp, "result.json")), \
                 mock.patch.object(grab, "LOG_FILE", os.path.join(tmp, "run.log")):
                grab.run_loop(state, "2026-12-08", 3, stop_at)
        self.assertFalse(accts[0].alive)
        self.assertEqual(len(state.orders), 1)
        self.assertEqual(state.orders[0]["account"], "账号2")


if __name__ == "__main__":
    unittest.main(verbosity=2)
