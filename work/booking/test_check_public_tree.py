#!/usr/bin/env python3
# 验证 tools/check-public-tree.sh 会拦截提交作者/提交者/提交说明里的个人身份信息。
import os
import shutil
import subprocess
import tempfile
import unittest


SCRIPT_REL = os.path.join("tools", "check-public-tree.sh")
REQUIRED_FILES = [
    ".github/workflows/test.yml",
    "README.md",
    "tools/check-public-tree.sh",
    ".claude/skills/verify-badminton/SKILL.md",
    ".githooks/pre-push",
    "work/booking/grab.py",
    "work/app/android/app/src/main/java/cn/edu/swun/badminton/MainActivity.kt",
    "work/app/android/app/src/main/java/cn/edu/swun/badminton/cardkey/CardKeyActivation.kt",
    "work/app/android/tools/check.sh",
]


GIT_ENV_LEAKS = (
    "GIT_DIR",
    "GIT_WORK_TREE",
    "GIT_INDEX_FILE",
    "GIT_OBJECT_DIRECTORY",
    "GIT_ALTERNATE_OBJECT_DIRECTORIES",
    "GIT_COMMON_DIR",
    "GIT_PREFIX",
)


def clean_env():
    env = os.environ.copy()
    for name in GIT_ENV_LEAKS:
        env.pop(name, None)
    env.setdefault("GIT_CONFIG_NOSYSTEM", "1")
    return env


def git(repo, args, env=None):
    full_env = clean_env()
    if env:
        full_env.update(env)
    return subprocess.run(
        ["git", *args],
        cwd=repo,
        env=full_env,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
        text=True,
        encoding="utf-8",
        errors="replace",
    )


class CommitMetaGuardTest(unittest.TestCase):
    def setUp(self):
        self.repo = tempfile.mkdtemp(prefix="check-public-tree-")
        self.addCleanup(shutil.rmtree, self.repo, ignore_errors=True)
        self.assertEqual(git(self.repo, ["init", "-q"]).returncode, 0)
        git(self.repo, ["config", "user.name", "Engineering Lead"])
        git(self.repo, ["config", "user.email", "engineering-lead@users.noreply.github.com"])
        src = os.path.join(os.path.dirname(os.path.dirname(os.path.dirname(
            os.path.abspath(__file__)))), SCRIPT_REL)
        dest = os.path.join(self.repo, SCRIPT_REL)
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        shutil.copy2(src, dest)
        os.chmod(dest, 0o755)
        for rel in REQUIRED_FILES:
            path = os.path.join(self.repo, rel)
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "a", encoding="utf-8"):
                pass
        self.assertEqual(git(self.repo, ["add", "-A"]).returncode, 0)
        self.assertEqual(
            git(self.repo, ["commit", "-q", "-m", "chore: 初始化测试仓库"]).returncode, 0
        )
        self.script = os.path.join(self.repo, SCRIPT_REL)

    def run_check(self, *args):
        return subprocess.run(
            [self.script, *args],
            cwd=self.repo,
            env=clean_env(),
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            encoding="utf-8",
            errors="replace",
        )

    def commit(self, message, author_name="Engineering Lead",
               author_email="engineering-lead@users.noreply.github.com",
               committer_name="Engineering Lead",
               committer_email="engineering-lead@users.noreply.github.com"):
        return git(
            self.repo,
            ["commit", "-q", "--allow-empty", "-m", message],
            env={
                "GIT_AUTHOR_NAME": author_name,
                "GIT_AUTHOR_EMAIL": author_email,
                "GIT_COMMITTER_NAME": committer_name,
                "GIT_COMMITTER_EMAIL": committer_email,
            },
        )

    def test_clean_commit_passes(self):
        r = self.run_check("--commit-range", "HEAD~1..HEAD")
        self.assertEqual(r.returncode, 0, r.stdout + r.stderr)
        self.assertIn("公开仓库检查通过", r.stdout)

    def test_forbidden_author_fails(self):
        bad_email = "bad" + "@" + "qq" + ".com"
        self.assertEqual(self.commit("chore: 正常提交", author_email=bad_email).returncode, 0)
        r = self.run_check("--commit-range", "HEAD~1..HEAD")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertIn("违规", r.stderr)
        self.assertIn("提交作者", r.stderr)

    def test_forbidden_committer_fails(self):
        bad_name = "Dong" + "Bo"
        self.assertEqual(self.commit("chore: 正常提交", committer_name=bad_name).returncode, 0)
        r = self.run_check("--commit-range", "HEAD~1..HEAD")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertIn("违规", r.stderr)
        self.assertIn("提交者", r.stderr)

    def test_forbidden_trailer_fails(self):
        bad_email = "bad" + "@" + "qq" + ".com"
        message = "chore: 正常提交\n\nCo-authored-by: Some One <%s>" % bad_email
        self.assertEqual(self.commit(message).returncode, 0)
        r = self.run_check("--commit-range", "HEAD~1..HEAD")
        self.assertEqual(r.returncode, 1, r.stdout + r.stderr)
        self.assertIn("违规", r.stderr)
        self.assertIn("提交说明", r.stderr)


if __name__ == "__main__":
    unittest.main()
