import datetime
import unittest

from tools.naming import court_label, shot_filename


class ShotFilenameTest(unittest.TestCase):
    def test_court_label(self):
        self.assertEqual(court_label("01号羽毛球场地"), "01号场")
        self.assertEqual(court_label("1~6号羽毛球区"), "1~6号羽毛球区")

    def test_filename_has_no_double_hao(self):
        start = datetime.datetime(2026, 12, 9, 18, 0)
        name = shot_filename("账号1", start, "01号羽毛球场地")
        self.assertEqual(name, "账号1-1209-1800-01号场.png")
        self.assertNotIn("号号", name)

    def test_filename_uses_account_not_person(self):
        start = datetime.datetime(2026, 12, 9, 20, 5)
        name = shot_filename("账号5", start, "05号羽毛球场地")
        self.assertEqual(name, "账号5-1209-2005-05号场.png")
        self.assertNotIn("张三", name)


if __name__ == "__main__":
    unittest.main()
