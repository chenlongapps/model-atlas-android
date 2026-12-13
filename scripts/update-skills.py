#!/usr/bin/env python3
"""Vendor official Android skills without checking out or executing upstream files."""

import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import re
import shutil
import stat
import subprocess
import sys
import tempfile
from dataclasses import dataclass

UPSTREAM = "https://github.com/android/skills.git"
MANIFEST = ".android-skills-sync.json"
LEGAL = {"LICENSE.txt": "ANDROID-SKILLS-LICENSE.txt", "NOTICE": "ANDROID-SKILLS-NOTICE",
         "NOTICE.txt": "ANDROID-SKILLS-NOTICE.txt", "COPYRIGHT": "ANDROID-SKILLS-COPYRIGHT",
         "COPYRIGHT.txt": "ANDROID-SKILLS-COPYRIGHT.txt"}
NAME = re.compile(r"[a-z0-9]+(?:-[a-z0-9]+)*")
SHA = re.compile(r"[0-9a-f]{40}")
FINGERPRINT = re.compile(r"100(?:644|755):[0-9a-f]{64}")
GIT_ENV = {k: v for k, v in os.environ.items() if not k.startswith("GIT_")}
GIT_ENV.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull,
               GIT_TERMINAL_PROMPT="0")


@dataclass(frozen=True)
class File:
    data: bytes
    mode: str = "100644"

    @property
    def fingerprint(self):
        return f"{self.mode}:{hashlib.sha256(self.data).hexdigest()}"


def git(repo, *args):
    return subprocess.run(["git", "-C", str(repo), *args], env=GIT_ENV,
                          capture_output=True, check=True, timeout=90).stdout


def path_parts(value):
    parts = value.split("/")
    for part in parts:
        if (part in ("", ".", "..") or part.endswith((" ", "."))
                or any(c in part for c in '\\:<>|?*"')
                or any(ord(c) < 32 or ord(c) == 127 for c in part)
                or part.casefold() in {".git", ".gitattributes", ".gitmodules"}
                or part.split(".")[0].casefold() in {
                    "con", "prn", "aux", "nul", *(f"com{i}" for i in range(1, 10)),
                    *(f"lpt{i}" for i in range(1, 10))
                }):
            raise ValueError(f"Unsafe path: {value!r}")
    return parts


def validate_paths(files):
    """Reject file/directory and case-folded collisions, including their parents."""
    seen = {}
    for path in files:
        parts = path_parts(path)
        for i in range(1, len(parts) + 1):
            prefix = "/".join(parts[:i])
            entry = (prefix, i == len(parts))
            key = prefix.casefold()
            if seen.setdefault(key, entry) != entry:
                raise ValueError(f"Conflicting paths: {prefix!r} and {seen[key][0]!r}")


def fetch(temp):
    source = temp / "upstream"
    git(temp, "-c", "http.followRedirects=false", "-c", "http.sslVerify=true",
        "-c", "fetch.fsckObjects=true", "clone", "--no-checkout", "--depth=1",
        "--single-branch", "--template=", "--", UPSTREAM, str(source))
    if git(source, "remote", "get-url", "origin").decode().strip() != UPSTREAM:
        raise ValueError("Unexpected upstream remote")
    default = git(source, "symbolic-ref", "refs/remotes/origin/HEAD").decode().strip()
    sha = git(source, "rev-parse", "--verify", "HEAD^{commit}").decode().strip()
    if (not default.startswith("refs/remotes/origin/") or not SHA.fullmatch(sha)
            or git(source, "rev-parse", "--verify", default).decode().strip() != sha):
        raise ValueError("Could not verify the official default branch and commit")
    return source, sha


def upstream_files(repo, sha):
    tree = {}
    for entry in git(repo, "ls-tree", "-rz", sha).split(b"\0"):
        if entry:
            header, raw_path = entry.split(b"\t", 1)
            mode, kind, oid = header.decode("ascii").split()
            tree[raw_path.decode("utf-8")] = (mode, kind, oid)
    roots = {}
    for name in tree:
        if PurePosixPath(name).name != "SKILL.md":
            continue
        parts = path_parts(name)
        if len(parts) < 2 or not NAME.fullmatch(parts[-2]):
            raise ValueError(f"Invalid upstream skill directory: {name!r}")
        skill, root = parts[-2], "/".join(parts[:-1])
        if skill in roots:
            raise ValueError(f"Duplicate flattened upstream skill name: {skill}")
        roots[skill] = root
    if not roots or "LICENSE.txt" not in tree:
        raise ValueError("Upstream is missing skills or its license")
    root_paths = set(roots.values())
    for root in root_paths:
        if any(str(parent) in root_paths for parent in PurePosixPath(root).parents):
            raise ValueError(f"Nested skill directories are ambiguous: {root}")
    output = {}
    total = 0
    for src, target in [
        (p, f"{name}/{p[len(root) + 1:]}") for name, root in roots.items()
        for p in tree if p.startswith(root + "/")
    ] + [(p, dest) for p, dest in LEGAL.items() if p in tree]:
        path_parts(src)
        mode, kind, oid = tree[src]
        if kind != "blob" or mode not in ("100644", "100755"):
            raise ValueError(f"Unsupported upstream file type: {src!r} ({mode})")
        size = int(git(repo, "cat-file", "-s", oid))
        total += size
        if size > 10_000_000 or total > 50_000_000:
            raise ValueError("Upstream skills exceed the vendoring size limit")
        output[target] = File(git(repo, "cat-file", "blob", oid), mode)
    validate_paths(output)
    if not output[LEGAL["LICENSE.txt"]].data.strip():
        raise ValueError("Upstream license is empty")
    return output, set(roots)


def snapshot(root):
    if root.is_symlink() or not root.is_dir():
        raise ValueError(f"Not a real directory: {root}")
    output = {}
    for p in root.rglob("*"):
        raw = p.lstat().st_mode
        if stat.S_ISDIR(raw):
            continue
        if not stat.S_ISREG(raw):
            raise ValueError(f"Symlink or special file in local skills: {p}")
        output[p.relative_to(root).as_posix()] = File(
            p.read_bytes(), "100755" if raw & stat.S_IXUSR else "100644")
    validate_paths(output)
    return output


def manifest_from(files):
    if MANIFEST not in files:
        return {"upstream_commit": None, "managed": {}}
    doc = json.loads(files[MANIFEST].data)
    if not isinstance(doc, dict) or doc.get("version") != 1 or not isinstance(doc.get("managed"), dict):
        raise ValueError("Invalid Android Skills manifest")
    if not isinstance(doc.get("upstream_commit"), str) or not SHA.fullmatch(doc["upstream_commit"]):
        raise ValueError("Invalid upstream commit in manifest")
    managed = doc["managed"]
    validate_paths(managed)
    for path, fingerprint in managed.items():
        if (path not in LEGAL.values() and
                ("/" not in path or not NAME.fullmatch(path.split("/")[0]))):
            raise ValueError(f"Manifest claims a path outside official skills: {path!r}")
        if not isinstance(fingerprint, str) or not FINGERPRINT.fullmatch(fingerprint):
            raise ValueError(f"Invalid manifest fingerprint: {path!r}")
    return doc


def plan(local, official, names, sha, occupied=()):
    state = manifest_from(local)
    managed = dict(state["managed"])
    original = dict(managed)
    result = dict(local)
    present = {p.split("/")[0] for p in local if p.count("/") == 1 and p.endswith("/SKILL.md")}
    local_only = set(occupied) | {p.split("/")[0] for p in local}
    new, updated, protected = [], [], []
    removed = sorted({p.split("/")[0] for p in managed if "/" in p} - names)
    for name in sorted(names):
        prefix = name + "/"
        theirs = {p: f for p, f in official.items() if p.startswith(prefix)}
        ours = {p: f for p, f in local.items() if p.startswith(prefix)}
        tracked = {p: fp for p, fp in managed.items() if p.startswith(prefix)}
        if not tracked and name.casefold() in {p.casefold() for p in local_only} and (
                ours.get(prefix + "SKILL.md") != theirs[prefix + "SKILL.md"]):
            protected.append(name)
            continue
        # Do not overwrite an edited or unowned file, or restore a local deletion.
        if any((local[p].fingerprint if p in local else None) != tracked.get(p)
               and local.get(p) != theirs.get(p)
               and not (p not in tracked and p in local and p in theirs
                        and local[p].data == theirs[p].data)
               for p in tracked.keys() | theirs.keys()):
            protected.append(name)
            continue
        for path in tracked.keys() - theirs.keys():
            result.pop(path, None)
            managed.pop(path)
        for path, file in theirs.items():
            result[path] = file
            managed[path] = file.fingerprint
        if name not in present:
            new.append(name)
        elif any(local.get(p) != f for p, f in theirs.items()) or tracked.keys() - theirs.keys():
            updated.append(name)
    for path in LEGAL.values():
        if path not in official:
            continue  # keep previously vendored notices
        ours = local.get(path)
        theirs = official[path]
        if ours != theirs and (ours.fingerprint if ours else None) != managed.get(path):
            raise ValueError(f"Local legal file conflicts with upstream: {path}")
        result[path] = theirs
        managed[path] = theirs.fingerprint
    if managed != original or result != local:
        document = {"version": 1, "upstream_commit": sha, "managed": managed}
        result[MANIFEST] = File((json.dumps(document, indent=2, sort_keys=True) + "\n").encode())
    validate_paths(result)
    after = {p.split("/")[0] for p in result if p.count("/") == 1 and p.endswith("/SKILL.md")}
    report = {
        "sha": sha, "before": len(present), "after": len(after),
        "new": new, "updated": updated, "removed": removed, "protected": protected,
        "files": (len(result.keys() - local.keys()),
                  sum(local[p] != result[p] for p in local.keys() & result.keys()),
                  len(local.keys() - result.keys())),
    }
    return result, report


def apply(root, before, after):
    if before == after:
        return
    # Everything is prepared and checked on the same filesystem before swapping.
    with tempfile.TemporaryDirectory(prefix=".skills-stage-", dir=root.parent) as tmp:
        staging, backup = Path(tmp) / "new", Path(tmp) / "old"
        shutil.copytree(root, staging)
        for path in sorted(before.keys() - after.keys()):
            item = staging / path
            item.unlink()
            while item.parent != staging and not any(item.parent.iterdir()):
                item = item.parent
                item.rmdir()
        for path, file in after.items():
            if before.get(path) != file:
                dest = staging / path
                dest.parent.mkdir(parents=True, exist_ok=True)
                dest.write_bytes(file.data)
                dest.chmod(0o755 if file.mode == "100755" else 0o644)
        if snapshot(staging) != after or snapshot(root) != before:
            raise ValueError("Skill files changed during staging; no update applied")
        root.rename(backup)
        try:
            staging.rename(root)
        except BaseException:
            backup.rename(root)
            raise


def markdown(report):
    lines = ["## Google Android Skills sync", "",
             f"- Upstream commit: [`{report['sha']}`](https://github.com/android/skills/commit/{report['sha']})",
             f"- Skills before → after: **{report['before']} → {report['after']}**"]
    for label, key in [("New skills", "new"), ("Updated skills", "updated"),
                       ("Removed upstream; kept locally", "removed"),
                       ("Local conflicts; kept untouched", "protected")]:
        lines.append(f"- {label}: " + (", ".join(f"`{x}`" for x in report[key]) or "None"))
    added, modified, deleted = report["files"]
    lines.append(f"- Files: **+{added} / ~{modified} / −{deleted}** (includes metadata and license)")
    return "\n".join(lines) + "\n"


def main():
    agents = Path.cwd() / ".agents"
    if agents.is_symlink() or not agents.is_dir():
        raise ValueError("Run from the ModelAtlas repository root (.agents must be a real directory)")
    root = agents / "skills"
    local = snapshot(root)
    with tempfile.TemporaryDirectory(prefix="android-skills-") as tmp:
        source, sha = fetch(Path(tmp))
        official, names = upstream_files(source, sha)
        after, report = plan(local, official, names, sha, (p.name for p in root.iterdir()))
    apply(root, local, after)
    print(markdown(report), end="")


if __name__ == "__main__":
    try:
        main()
    except (ValueError, OSError, subprocess.SubprocessError) as exc:
        print(f"Android Skills sync failed: {exc}", file=sys.stderr)
        sys.exit(1)
