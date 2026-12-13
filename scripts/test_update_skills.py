"""Run with python3 -m unittest discover -s scripts -p 'test_update_skills.py'."""

import importlib.util
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("update_skills", Path(__file__).with_name("update-skills.py"))
sync = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = sync
SPEC.loader.exec_module(sync)

A, B, C = ("1" * 40, "2" * 40, "3" * 40)
File = sync.File
LICENSE = sync.LEGAL["LICENSE.txt"]


class SyncTest(unittest.TestCase):
    def test_install_update_remove_and_no_op(self):
        local = {"styles/SKILL.md": File(b"custom"), "first/SKILL.md": File(b"first"),
                 "first/local.txt": File(b"keep")}
        official = {LICENSE: File(b"Apache 2.0"), "first/SKILL.md": File(b"first"),
                    "first/scripts/demo.sh": File(b"exit 19\n", "100755"),
                    "gone/SKILL.md": File(b"keep after removal")}
        one, report = sync.plan(local, official, {"first", "gone"}, A)
        self.assertEqual(report["new"], ["gone"])
        self.assertEqual(report["updated"], ["first"])
        self.assertEqual(report["files"], (4, 0, 0))
        self.assertEqual(one["styles/SKILL.md"], local["styles/SKILL.md"])
        v2 = {LICENSE: official[LICENSE], "first/SKILL.md": File(b"new"),
              "first/references/notes.md": File(b"ref"), "later/SKILL.md": File(b"second")}
        two, report = sync.plan(one, v2, {"first", "later"}, B)
        self.assertEqual(report["new"], ["later"])
        self.assertEqual(report["updated"], ["first"])
        self.assertEqual(report["removed"], ["gone"])
        self.assertEqual(report["files"], (2, 2, 1))
        self.assertEqual(two["gone/SKILL.md"], one["gone/SKILL.md"])
        self.assertEqual(two["first/local.txt"], local["first/local.txt"])
        same, report = sync.plan(two, v2, {"first", "later"}, C)
        self.assertEqual(same, two)
        self.assertEqual(report["files"], (0, 0, 0))
        self.assertEqual(sync.manifest_from(same)["upstream_commit"], B)

    def test_local_collisions_and_edits_are_protected(self):
        official = {LICENSE: File(b"license"), "a/SKILL.md": File(b"official"),
                    "a/scripts/run": File(b"script", "100755")}
        local = {"a/SKILL.md": File(b"custom")}
        result, report = sync.plan(local, official, {"a"}, A)
        self.assertEqual(report["protected"], ["a"])
        self.assertNotIn("a/scripts/run", result)
        base, _ = sync.plan({"a/SKILL.md": File(b"official"),
                             "a/scripts/run": File(b"script")}, official, {"a"}, A)
        self.assertEqual(base["a/scripts/run"].mode, "100755")
        base["a/scripts/run"] = File(b"local edit", "100755")
        result, report = sync.plan(base, {**official, "a/SKILL.md": File(b"new official")}, {"a"}, B)
        self.assertEqual(report["protected"], ["a"])
        self.assertEqual(result, base)

    def test_paths_reject_traversal_nested_conflicts_and_git_config(self):
        for files in [("../out",), ("a/../x",), ("a/.Git/config",), ("a/.gitattributes",),
                      ("a/b", "A/C"), ("a/b", "a/b/c"), ("a/CON.txt",)]:
            with self.subTest(files=files), self.assertRaises(ValueError):
                sync.validate_paths(files)

    def test_git_discovery_reads_assets_but_rejects_duplicate_roots_and_symlinks(self):
        with tempfile.TemporaryDirectory() as tmp:
            repo = Path(tmp)
            subprocess.run(["git", "init", "-q", tmp], check=True)
            (repo / "nested/example/resources").mkdir(parents=True)
            (repo / "nested/example/SKILL.md").write_text("skill")
            (repo / "nested/example/resources/data").write_bytes(b"\xff\x00")
            (repo / "LICENSE.txt").write_text("lic")
            def commit():
                sync.git(repo, "add", ".")
                sync.git(repo, "-c", "user.name=Test", "-c", "user.email=test@example.invalid",
                         "commit", "-m", "test")
                return sync.git(repo, "rev-parse", "HEAD").decode().strip()
            output, names = sync.upstream_files(repo, commit())
            self.assertEqual(names, {"example"})
            self.assertEqual(output["example/resources/data"], File(b"\xff\x00"))
            link = repo / "nested/example/link"
            link.symlink_to("../../LICENSE.txt")
            with self.assertRaisesRegex(ValueError, "Unsupported upstream file type"):
                sync.upstream_files(repo, commit())
            link.unlink()
            duplicate = repo / "other/example"
            duplicate.mkdir(parents=True)
            (duplicate / "SKILL.md").write_text("other")
            with self.assertRaisesRegex(ValueError, "Duplicate flattened"):
                sync.upstream_files(repo, commit())

    def test_stages_and_rolls_back_without_partial_changes(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp) / "skills"
            root.mkdir()
            (root / "old").write_bytes(b"old")
            before = sync.snapshot(root)
            after = {"new": File(b"new", "100755")}
            rename = Path.rename
            def fail_second_rename(source, destination):
                if source.name == "new":
                    raise OSError("simulated filesystem failure")
                return rename(source, destination)
            with patch.object(Path, "rename", fail_second_rename), self.assertRaises(OSError):
                sync.apply(root, before, after)
            self.assertEqual(sync.snapshot(root), before)
            sync.apply(root, before, after)
            self.assertEqual(sync.snapshot(root), after)
            (root / "link").symlink_to("new")
            with self.assertRaisesRegex(ValueError, "Symlink"):
                sync.snapshot(root)


if __name__ == "__main__":
    unittest.main()
