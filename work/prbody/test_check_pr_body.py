import unittest

from check_pr_body import check_pr_body

GOOD = """## Summary

加了 PR 正文模板检查。

## Evidence

```text
python3 -m unittest: 4 passed
```

## Merge Danger

**Door:** 双向门，只看正文。

**Blast Radius:** `single-module`
"""


class CheckPrBodyTest(unittest.TestCase):
    def codes(self, body):
        return [issue["code"] for issue in check_pr_body(body)["issues"]]

    def test_good_body_passes(self):
        result = check_pr_body(GOOD)
        self.assertTrue(result["ok"], result["issues"])

    def test_missing_section_fails(self):
        body = GOOD.replace("## Evidence", "## Notes")
        codes = self.codes(body)
        self.assertIn("missing-heading", codes)

    def test_out_of_order_fails(self):
        body = GOOD.replace("## Summary", "## TMP").replace("## Evidence", "## Summary").replace("## TMP", "## Evidence")
        codes = self.codes(body)
        self.assertIn("heading-order", codes)

    def test_empty_section_fails(self):
        body = "## Summary\n\n## Evidence\n\n有内容\n\n## Merge Danger\n\n**Door:** 双向门\n\n**Blast Radius:** `single-module`\n"
        codes = self.codes(body)
        self.assertIn("empty-section", codes)

    def test_merge_danger_needs_door_and_blast_radius(self):
        body = GOOD.replace("**Door:** 双向门，只看正文。", "只看正文。")
        codes = self.codes(body)
        self.assertIn("missing-door", codes)
        body = GOOD.replace("**Blast Radius:** `single-module`", "影响很小")
        codes = self.codes(body)
        self.assertIn("missing-blast-radius", codes)

    def test_headings_in_code_fence_ignored(self):
        body = GOOD.replace("python3 -m unittest: 4 passed", "## Evidence\n\npython3 -m unittest: 4 passed")
        self.assertTrue(check_pr_body(body)["ok"])


if __name__ == "__main__":
    unittest.main()
