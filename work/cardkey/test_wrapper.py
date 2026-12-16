import importlib.machinery
import importlib.util
import io
import json
import os
import stat
import sys
import tempfile
import unittest
from pathlib import Path
from unittest import mock

HERE = Path(__file__).resolve().parent
SCRIPT = HERE / "rea-cardkey"


def load_module():
    loader = importlib.machinery.SourceFileLoader("rea_cardkey", str(SCRIPT))
    spec = importlib.util.spec_from_loader("rea_cardkey", loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


class FakeCompleted:
    def __init__(self, returncode=0, stdout="", stderr=""):
        self.returncode = returncode
        self.stdout = stdout
        self.stderr = stderr


def wb_json(exit_code=0, stdout="", stderr=""):
    return FakeCompleted(
        0,
        json.dumps({"exit_code": exit_code, "stdout": stdout, "stderr": stderr}),
        "",
    )


class HealthTests(unittest.TestCase):
    def setUp(self):
        self.mod = load_module()

    def test_health_command_uses_cert_and_no_insecure(self):
        cmd = self.mod.build_health_command()
        self.assertEqual(cmd[0], "curl")
        self.assertNotIn("-k", cmd)
        self.assertNotIn("--insecure", cmd)
        self.assertIn("--cacert", cmd)
        cert = cmd[cmd.index("--cacert") + 1]
        self.assertEqual(cert, str(HERE / "server-cert.pem"))
        self.assertTrue(Path(cert).is_file())
        self.assertIn("https://47.108.21.100:8443/healthz", cmd)
        self.assertNotIn("-k", self.mod.HEALTH_URL)

    def test_health_success_prints_body(self):
        calls = []

        def fake_run(cmd, **kwargs):
            calls.append(cmd)
            return FakeCompleted(0, '{"ok":true}\n', "")

        out = io.StringIO()
        with mock.patch.object(self.mod.subprocess, "run", side_effect=fake_run):
            with mock.patch.dict(os.environ, {"PYTHONIOENCODING": "utf-8"}):
                with mock.patch("sys.stdout", out):
                    rc = self.mod.main(["health"])
        self.assertEqual(rc, 0)
        self.assertEqual(len(calls), 1)
        self.assertEqual(calls[0][0], "curl")
        self.assertEqual(out.getvalue().strip(), '{"ok":true}')

    def test_health_curl_failure_nonzero(self):
        err = io.StringIO()
        with mock.patch.object(
            self.mod.subprocess,
            "run",
            return_value=FakeCompleted(60, "", "SSL certificate problem"),
        ):
            with mock.patch("sys.stderr", err):
                with self.assertRaises(SystemExit) as ctx:
                    self.mod.main(["health"])
        self.assertNotEqual(ctx.exception.code, 0)
        self.assertIn("健康检查失败", err.getvalue())

    def test_health_bad_body_nonzero(self):
        err = io.StringIO()
        with mock.patch.object(
            self.mod.subprocess,
            "run",
            return_value=FakeCompleted(0, "<html>oops</html>", ""),
        ):
            with mock.patch("sys.stderr", err):
                with self.assertRaises(SystemExit) as ctx:
                    self.mod.main(["health"])
        self.assertNotEqual(ctx.exception.code, 0)


class CreateOutTests(unittest.TestCase):
    def setUp(self):
        self.mod = load_module()
        self.tmpdir = tempfile.mkdtemp(prefix="rea-cardkey-test-")
        self.addCleanup(self._cleanup)

    def _cleanup(self):
        import shutil

        shutil.rmtree(self.tmpdir, ignore_errors=True)

    def _capture(self, argv, side_effect):
        out, err = io.StringIO(), io.StringIO()
        remote_calls = []

        def fake_run(cmd, **kwargs):
            remote_calls.append(cmd)
            return side_effect(cmd, kwargs)

        with mock.patch.object(self.mod.subprocess, "run", side_effect=fake_run):
            with mock.patch("sys.stdout", out), mock.patch("sys.stderr", err):
                try:
                    rc = self.mod.main(argv)
                except SystemExit as exc:
                    rc = exc.code if isinstance(exc.code, int) else 1
        return rc, out.getvalue(), err.getvalue(), remote_calls

    def test_unwritable_target_does_not_call_remote(self):
        bad_target = "/dev/null/x/out.txt"
        rc, out, err, calls = self._capture(
            ["create", "--count", "2", "--label", "t", "--out", bad_target],
            lambda cmd, kw: wb_json(0, "PLAINTEXT-1\n"),
        )
        self.assertNotEqual(rc, 0)
        self.assertEqual(calls, [])
        self.assertIn("无法写入", err)
        self.assertNotIn("PLAINTEXT-1", out)

    def test_temp_file_failure_does_not_call_remote(self):
        # 目录存在但只读时，mkstemp 失败，不能调用远端。
        ro_dir = os.path.join(self.tmpdir, "ro")
        os.makedirs(ro_dir)
        os.chmod(ro_dir, 0o500)
        self.addCleanup(lambda: os.chmod(ro_dir, 0o700))
        target = os.path.join(ro_dir, "out.txt")
        rc, out, err, calls = self._capture(
            ["create", "--count", "1", "--out", target],
            lambda cmd, kw: wb_json(0, "PLAINTEXT-1\n"),
        )
        self.assertNotEqual(rc, 0)
        self.assertEqual(calls, [])
        self.assertFalse(os.path.exists(target))

    def test_success_writes_0600_file_and_hides_plaintext(self):
        target = os.path.join(self.tmpdir, "cards.txt")
        remote_stdout = (
            "序号\t标签\t状态\t卡密（仅此一次显示，请立即保存）\n"
            "0099\twrapper-out-verify\tenabled\tREA-0099-SECRET-PLAINTEXT\n"
            "已创建 1 张卡密；数据库只保存哈希，明文无法再查出。\n"
        )
        rc, out, err, calls = self._capture(
            ["create", "--count", "1", "--label", "wrapper-out-verify", "--out", target],
            lambda cmd, kw: wb_json(0, remote_stdout),
        )
        self.assertEqual(rc, 0)
        self.assertEqual(len(calls), 1)
        self.assertEqual(calls[0][0], "workbench")
        # --out 不能传远端
        remote_cmd = calls[0][calls[0].index("--command") + 1]
        self.assertNotIn("--out", remote_cmd)
        with open(target, "rb") as fh:
            content = fh.read()
        self.assertEqual(content, remote_stdout.encode("utf-8"))
        mode = stat.S_IMODE(os.stat(target).st_mode)
        self.assertEqual(mode, 0o600)
        # 终端不含明文卡密行
        self.assertNotIn("REA-0099-SECRET-PLAINTEXT", out)
        self.assertIn(target, out)
        self.assertIn("已创建 1 张卡密", out)
        # 不留临时文件
        leftovers = [n for n in os.listdir(self.tmpdir) if n.startswith(".rea-cardkey-")]
        self.assertEqual(leftovers, [])

    def test_remote_failure_leaves_no_file_and_nonzero(self):
        target = os.path.join(self.tmpdir, "cards.txt")
        rc, out, err, calls = self._capture(
            ["create", "--count", "1", "--out", target],
            lambda cmd, kw: wb_json(1, "", "boom: db locked"),
        )
        self.assertNotEqual(rc, 0)
        self.assertEqual(len(calls), 1)
        self.assertFalse(os.path.exists(target))
        self.assertEqual(os.listdir(self.tmpdir), [])
        self.assertIn("boom", err)

    def test_without_out_prints_plaintext_to_stdout(self):
        remote_stdout = "0099\tenabled\tREA-0099-PLAINTEXT\n"
        rc, out, err, calls = self._capture(
            ["create", "--count", "1", "--label", "x"],
            lambda cmd, kw: wb_json(0, remote_stdout),
        )
        self.assertEqual(rc, 0)
        self.assertEqual(len(calls), 1)
        self.assertIn("REA-0099-PLAINTEXT", out)
        remote_cmd = calls[0][calls[0].index("--command") + 1]
        self.assertNotIn("--out", remote_cmd)

    def test_out_not_passed_to_remote_command(self):
        ns = self.mod.build_parser().parse_args(
            ["create", "--count", "3", "--label", "a b", "--out", "/tmp/x"]
        )
        remote = self.mod.build_remote_command(ns)
        self.assertNotIn("--out", remote)
        self.assertNotIn("/tmp/x", remote)
        self.assertIn("--count 3", remote)
        self.assertIn("'a b'", remote)


if __name__ == "__main__":
    unittest.main()
