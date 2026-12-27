"""Build the Pages manifest from the latest public Android release."""

import hashlib
import json
import re
import subprocess
import sys
from datetime import datetime
from pathlib import Path


def manifest(release, raw):
    tag = release["tag_name"]
    if release["draft"] or release["prerelease"] or not re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+", tag):
        raise ValueError("Expected a published stable release")
    datetime.fromisoformat(release["published_at"].replace("Z", "+00:00"))
    apk = f"ModelAtlas-{tag}.apk"
    data = json.loads(raw)
    for name, digest, size in (
        ("update.json", hashlib.sha256(raw).hexdigest(), len(raw)),
        (apk, data["sha256"], data["size"]),
    ):
        asset, = [a for a in release["assets"] if a["name"] == name]
        if (asset["state"] != "uploaded" or asset["size"] != size
                or asset["digest"] != f"sha256:{digest}"):
            raise ValueError(f"Release mismatch: {name}")
    if (data["versionName"] != tag[1:] or data["apk"] != apk
            or data["packageName"] != "io.github.chenlongapps.modelatlas"
            or not re.fullmatch("[0-9a-f]{64}", data["sha256"])
            or not 0 < data["size"] <= 512 * 1024 * 1024 or data["versionCode"] <= 0
            or data["minSdk"] <= 0 or not isinstance(data["abis"], list)):
        raise ValueError("Invalid update.json")
    data.update(published=release["published_at"], notes=release["body"] or "")
    result = (json.dumps(data, ensure_ascii=False, sort_keys=True) + "\n").encode()
    if len(result) > 256 * 1024:
        raise ValueError("Manifest exceeds 256 KiB")
    return result


if __name__ == "__main__":
    repo, output = sys.argv[1:]
    latest = json.loads(subprocess.check_output(["gh", "api", f"repos/{repo}/releases/latest"]))
    payload = subprocess.check_output([
        "gh", "release", "download", latest["tag_name"], "--repo", repo,
        "--pattern", "update.json", "--output", "-",
    ])
    Path(output).write_bytes(manifest(latest, payload))
