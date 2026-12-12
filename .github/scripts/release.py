"""Run from the repository root. Only the build command needs signing secrets."""
import base64
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

PACKAGE = "io.github.chenlongapps.modelatlas"
APK = Path("app/build/outputs/apk/release/app-release.apk")


def require(condition, message):
    if not condition:
        raise SystemExit(message)


def version(tag):
    source = Path("app/build.gradle.kts").read_text()
    name, = re.findall(r'^\s*versionName\s*=\s*"(\d+\.\d+\.\d+)"\s*$', source, re.M)
    code, = re.findall(r"^\s*versionCode\s*=\s*([1-9]\d*)\s*$", source, re.M)
    require(tag == f"v{name}", f"Expected tag v{name}")
    return name, code


def sign(directory):
    encoded = os.environ.pop("ANDROID_KEYSTORE_BASE64")
    props = {
        "storePassword": os.environ.pop("ANDROID_KEYSTORE_PASSWORD"),
        "keyAlias": os.environ.pop("ANDROID_KEY_ALIAS"),
        "keyPassword": os.environ.pop("ANDROID_KEY_PASSWORD"),
    }
    require(encoded.strip() and all(props.values()), "Missing signing secrets")
    store = Path(directory) / "release.jks"
    store.write_bytes(base64.b64decode("".join(encoded.split()), validate=True))
    store.chmod(0o600)
    certificate = subprocess.run([
        "keytool", "-exportcert", "-keystore", store, "-alias", props["keyAlias"],
        "-storepass:env", "STORE_PASSWORD",
    ], env={**os.environ, "STORE_PASSWORD": props["storePassword"]}, capture_output=True)
    require(certificate.returncode == 0 and certificate.stdout, "Cannot export signing certificate")
    props["storeFile"] = str(store.resolve())
    # Bash preserves dotted ORG_GRADLE_PROJECT_* names across the wrapper.
    env = {f"ORG_GRADLE_PROJECT_modelAtlas.release.{k}": v for k, v in props.items()}
    subprocess.run([
        "bash", "./gradlew", "--no-daemon", "--no-configuration-cache",
        "--no-build-cache", ":app:assembleRelease",
    ], env={**os.environ, **env}, check=True)
    return hashlib.sha256(certificate.stdout).hexdigest()


def verify(apk, name, code, fingerprint):
    tools = Path(os.environ["ANDROID_HOME"]) / "build-tools/36.0.0"
    certs = subprocess.check_output(
        [tools / "apksigner", "verify", "--print-certs", apk], text=True
    )
    digests = re.findall(r"certificate SHA-256 digest: (\w+)", certs)
    require(digests == [fingerprint] and "android debug" not in certs.lower(),
            "Unexpected signing certificate")

    def dump(kind, *args):
        return subprocess.check_output([tools / "aapt2", "dump", kind, apk, *args], text=True)

    badging = dump("badging")
    require(badging.startswith(f"package: name='{PACKAGE}' versionCode='{code}' versionName='{name}' ")
            and "application-label:'Model Atlas'" in badging, "Unexpected APK identity")
    manifest = dump("xmltree", "--file", "AndroidManifest.xml")
    require(f'"{PACKAGE}.androidx-startup"' in manifest
            and not re.search(r"android:(debuggable|testOnly)\(.*\)=true", manifest)
            and "application-debuggable" not in badging, "Unexpected release manifest")
    require(not re.search(r"string/debug_|drawable/ic_(launcher_)?debug|Model Atlas Debug",
                          dump("resources")), "Debug resources found")

    # R8 can rename or inline debug implementations. Check original names too.
    mapping = Path("app/build/outputs/mapping/release/mapping.txt").read_bytes()
    require(not re.search(rb"modelatlas\.ui\.debug\.(?!DebugFeature\b)", mapping),
            "Debug implementation found in R8 mapping")
    with zipfile.ZipFile(apk) as archive:
        for entry in archive.infolist():
            require(not entry.filename.lower().endswith(
                ("llm-debug-prefill.properties", "local.properties", ".jks", ".keystore")),
                "Private file found in APK")
            data = archive.read(entry)
            require(b"LLM_TEST_" not in data and b"llm-debug-prefill.properties" not in data
                    and not re.search(rb"modelatlas/ui/debug/(?!DebugFeature(\$\$ExternalSyntheticLambda\d+)?;)", data),
                    "Debug or test markers found in APK")

    return apk_metadata(badging)


def apk_metadata(badging):
    package, code, name = re.search(
        r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", badging
    ).groups()
    minimum = re.search(r"^(?:minSdkVersion|sdkVersion):'(\d+)'", badging, re.M)
    native = re.search(r"^native-code: (.+)$", badging, re.M)
    require(minimum and "maxSdkVersion:" not in badging, "Unsupported APK SDK constraints")
    return dict(packageName=package, versionCode=int(code), versionName=name,
                minSdk=int(minimum[1]), abis=re.findall(r"'([^']+)'", native[1]) if native else [])


def main():
    tag = os.environ["GITHUB_REF_NAME"]
    name, code = version(tag)
    if sys.argv[1:] == ["check"]:
        return
    require(sys.argv[1:] == ["build"], "Expected check or build")
    with tempfile.TemporaryDirectory(dir=os.environ["RUNNER_TEMP"]) as directory:
        fingerprint = sign(directory)
    metadata = verify(APK, name, code, fingerprint)
    output = Path("dist")
    output.mkdir()
    target = output / f"ModelAtlas-{tag}.apk"
    shutil.copyfile(APK, target)
    digest = hashlib.sha256(target.read_bytes()).hexdigest()
    metadata.update(size=target.stat().st_size, sha256=digest, apk=target.name)
    (output / "update.json").write_text(json.dumps(metadata, sort_keys=True) + "\n")
    (output / "SHA256SUMS.txt").write_text(f"{digest}  {target.name}\n")


if __name__ == "__main__":
    main()
