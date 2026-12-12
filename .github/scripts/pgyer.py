"""Check PGYER before handing a published APK to the official upload action."""
import json
import os
import re
from urllib.parse import urlencode
from urllib.request import HTTPRedirectHandler, build_opener

from release import PACKAGE, require


# Never forward the credential to a redirect target or log API response bodies.
class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def query(endpoint, **params):
    key = os.environ.get("PGYER_API_KEY", "").strip()
    require(key, "Missing PGYER_API_KEY")
    body = urlencode({"_api_key": key, **params}).encode()
    try:
        with build_opener(NoRedirect).open(
            f"https://www.pgyer.com/apiv2/app/{endpoint}", body, timeout=30
        ) as response:
            result = json.load(response)
    except (OSError, ValueError):
        raise SystemExit(f"PGYER {endpoint} request failed or returned invalid JSON") from None
    require(result["code"] == 0, f"PGYER {endpoint} rejected the request")
    return result["data"]


def find_version(key, version):
    page = 1
    while True:
        history = query("builds", appKey=key, page=page)
        pages = int(history["pageCount"])
        require(int(history["currentPage"]) == page <= pages and history["list"],
                "Incomplete PGYER version history")
        for build in history["list"]:
            if build["buildVersion"] == version:
                require(build["buildKey"], "Missing PGYER build key")
                return build["buildKey"]
        if page == pages:
            return None
        page += 1


def existing_build(version):
    # listMy is a bare paginated array. builds includes explicit page counts.
    seen = set()
    page = 1
    while True:
        apps = query("listMy", page=page)
        require(isinstance(apps, list), "Unexpected PGYER app list")
        if not apps:
            return None
        for app in apps:
            key = app["appKey"]
            require(key and key not in seen, "Ambiguous PGYER app pagination")
            seen.add(key)
            if str(app["buildType"]) != "2" or app["buildIdentifier"] != PACKAGE:
                continue
            if app["buildVersion"] == version:
                require(app["buildKey"], "Missing PGYER build key")
                return app["buildKey"]
            match = find_version(key, version)
            if match:
                return match
        page += 1


if __name__ == "__main__":
    tag = os.environ["RELEASE_TAG"]
    build_key = existing_build(tag[1:])
    if build_key is None:
        with open(os.environ["GITHUB_OUTPUT"], "a") as output:
            print("upload=true", file=output)
    else:
        require(re.fullmatch(r"[A-Za-z0-9_-]+", build_key), "Invalid PGYER build key")
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a") as summary:
            print(f"蒲公英已有同版本，跳过上传 · [下载 {tag}](https://www.pgyer.com/{build_key})", file=summary)
