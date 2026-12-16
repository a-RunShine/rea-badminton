"""卡密存储逻辑单测：python3 -m unittest（在 work/cardkey 目录下）。"""

from __future__ import annotations

import tempfile
import unittest
from pathlib import Path

import store


class StoreTest(unittest.TestCase):
    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.db = str(Path(self.tmp.name) / "test.db")
        self.conn = store.connect(self.db)
        store.init_db(self.conn)

    def tearDown(self) -> None:
        self.conn.close()
        self.tmp.cleanup()

    def test_create_format_and_hash_only(self) -> None:
        cards = store.create_cards(self.conn, 3, "测试")
        self.assertEqual([s for s, _ in cards], ["0001", "0002", "0003"])
        for serial, plain in cards:
            self.assertRegex(plain, r"^REA-\d{4}-[A-Z0-9]{4}-[A-Z0-9]{4}$")
            self.assertNotIn(plain, self.conn.execute("SELECT key_hash FROM cardkeys").fetchall()[int(serial) - 1]["key_hash"])
        row = self.conn.execute("SELECT * FROM cardkeys WHERE serial = '0001'").fetchone()
        self.assertEqual(row["status"], "enabled")
        self.assertEqual(row["label"], "测试")

    def test_next_serial_continues(self) -> None:
        store.create_cards(self.conn, 2)
        cards = store.create_cards(self.conn, 1)
        self.assertEqual(cards[0][0], "0003")

    def test_normalize_and_hash(self) -> None:
        cards = store.create_cards(self.conn, 1)
        _, plain = cards[0]
        variants = [
            plain,
            plain.lower(),
            "  " + plain.replace("-", " ") + " ",
            plain.replace("-", ""),
            plain.replace("-", " - "),
        ]
        hashes = {store.hash_card_key(v) for v in variants}
        self.assertEqual(len(hashes), 1)

    def test_activate_flow(self) -> None:
        _, plain = store.create_cards(self.conn, 1)[0]
        r = store.activate(self.conn, plain, "install-a")
        self.assertEqual(r, {"valid": True, "serial": "0001"})
        self.assertEqual(self._count("0001"), 1)
        # 同一安装重复验证不增加计数
        r = store.activate(self.conn, plain.lower(), "install-a")
        self.assertEqual(r, {"valid": True, "serial": "0001"})
        self.assertEqual(self._count("0001"), 1)
        # 换安装编号计数 +1
        store.activate(self.conn, plain, "install-b")
        self.assertEqual(self._count("0001"), 2)

    def test_disable_enable(self) -> None:
        _, plain = store.create_cards(self.conn, 1)[0]
        store.set_status(self.conn, "0001", "disabled")
        self.assertEqual(
            store.activate(self.conn, plain, "x"), {"valid": False, "reason": "disabled"}
        )
        store.set_status(self.conn, "0001", "enabled")
        self.assertEqual(
            store.activate(self.conn, plain, "x"), {"valid": True, "serial": "0001"}
        )

    def test_invalid(self) -> None:
        store.create_cards(self.conn, 1)
        self.assertEqual(
            store.activate(self.conn, "REA-9999-AAAA-BBBB", "x"),
            {"valid": False, "reason": "invalid"},
        )
        self.assertEqual(
            store.activate(self.conn, "garbage", "x"), {"valid": False, "reason": "invalid"}
        )
        self.assertEqual(
            store.activate(self.conn, "", "x"), {"valid": False, "reason": "invalid"}
        )

    def test_mask_never_full(self) -> None:
        _, plain = store.create_cards(self.conn, 1)[0]
        masked = store.mask_card_key(plain)
        self.assertNotIn(plain.replace("-", ""), masked)
        self.assertTrue(masked.startswith("REA"))

    def _count(self, serial: str) -> int:
        return self.conn.execute(
            "SELECT COUNT(*) AS n FROM activations WHERE serial = ?", (serial,)
        ).fetchone()["n"]


if __name__ == "__main__":
    unittest.main()
