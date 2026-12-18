#!/usr/bin/env python3
"""Builds Ephyra's own F-Droid repository from the published GitHub releases (#1191).

    python3 .github/scripts/fdroid-repo/build.py OUT [--cache DIR] [--platforms phone,tv]
                                                     [--keep 2] [--throwaway-key]
    python3 .github/scripts/fdroid-repo/build.py --check-size SITE [--limit BYTES]
    python3 .github/scripts/fdroid-repo/build.py --check-live X.Y.Z

It takes the newest `--keep` stable releases (vX.Y.Z, not a draft or prerelease) that are
complete for each platform, downloads their libre APKs, checks every one against the release's
checksum file, the release signing certificate, the package name, version and ABI, and runs
`fdroid update` on them. The signed repository is written to OUT/repo. The APKs are the ones on
GitHub, byte for byte.

A release without its checksum file is still being published (release.yml uploads it with the
APKs) and is passed over. A release that has the checksum file but misses an APK, or an APK that
does not match, stops the build: nothing is written to OUT and pages.yml deploys nothing.

The index is signed with the repository key, which is not the app's key. In CI the keystore
comes from FDROID_REPO_KEYSTORE (a path), FDROID_REPO_KEYSTORE_PASSWORD and FDROID_REPO_KEY_ALIAS;
the certificate must have the fingerprint REPO_FINGERPRINT below, or the build stops, so a wrong
key never reaches the clients. `--throwaway-key` signs with a new key instead, for a dry run.

Needs `fdroid` (pip install fdroidserver), a JDK, and the Android SDK's build-tools (apksigner,
aapt2) under ANDROID_HOME. GITHUB_TOKEN (or `gh auth token`) for the GitHub API.

A release can be left out with `--skip-tags` (in CI the repository variable FDROID_SKIP_TAGS), for
one whose assets are broken and that a newer patch release replaces: it then counts as if it were
not there.

`--check-size` adds up the files of a composed site and fails when it is over the GitHub Pages
limit, so that the deploy never fails half-way. `--check-live` reads the published index and fails
unless it has the version (the release skill runs it after a release).
"""

import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile
from pathlib import Path

GITHUB_REPO = os.environ.get("GITHUB_REPOSITORY", "midasvo/ephyra")
APP_ID = "nl.midasvo.findroid.ce"
REPO_URL = "https://midasvo.nl/ephyra/fdroid/repo"
# SHA-256 of the repository's signing certificate: the fingerprint in the import link.
REPO_FINGERPRINT = "F9E7402317205E310A9A56B005D99B6CD916A9FEE08F6D28067678E2D4BEEC43"
# SHA-256 of the certificate that signs every release APK (the same as in the F-Droid recipe).
APK_CERT = "e2d940cbed02a4719a2dc0e54735c4565a7b7b4549b75a820bd723546fd498f3"
ABIS = ["arm64-v8a", "armeabi-v7a", "x86", "x86_64"]
# The APK file name per platform; `-libre-` alone would also match the TV APKs.
PLATFORMS = {
    "phone": "ephyra-v{version}-libre-{abi}.apk",
    "tv": "ephyra-v{version}-libre-tv-{abi}.apk",
}
STABLE_TAG = re.compile(r"^v(\d+)\.(\d+)\.(\d+)$")
# GitHub Pages refuses a site over 1 GB. Leave room for what the site itself grows by.
SIZE_LIMIT = 1_000_000_000
HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[2]
FASTLANE = ROOT / "fastlane/metadata/android/en-US"


class RepoError(Exception):
    pass


def log(message):
    print(message, flush=True)


# --- Choosing the releases -------------------------------------------------------------------


def version_code(version, platform):
    major, minor, patch = (int(p) for p in version.split("."))
    code = major * 1_000_000 + minor * 10_000 + patch * 100
    return code + 1 if platform == "tv" else code


def sums_name(tag):
    return f"ephyra-{tag}-sha256sums.txt"


def stable_releases(releases):
    """The published stable releases, newest version first."""
    stable = []
    for release in releases:
        match = STABLE_TAG.match(release.get("tag_name", ""))
        if not match or release.get("draft") or release.get("prerelease"):
            continue
        if int(match.group(1)) < 2:  # below v2 are Findroid's tags
            continue
        stable.append((tuple(int(g) for g in match.groups()), release))
    stable.sort(key=lambda item: item[0], reverse=True)
    return [release for _, release in stable]


def select(releases, platforms, keep, skip_tags=()):
    """Picks the newest `keep` complete releases per platform.

    Returns {platform: [(version, release, [apk names])]}, newest first. A release without its
    checksum file is passed over (still being published); one with the file but without every
    APK of a platform is an error.
    """
    chosen = {platform: [] for platform in platforms}
    known = {release.get("tag_name") for release in releases}
    for tag in sorted(set(skip_tags) - known):
        log(f"::warning::the skip list names {tag}, which is no release")
    for release in stable_releases(releases):
        tag = release["tag_name"]
        version = tag[1:]
        if tag in skip_tags:
            log(f"{tag}: left out (skip list)")
            continue
        assets = {asset["name"] for asset in release.get("assets", [])}
        if sums_name(tag) not in assets:
            log(f"{tag}: no {sums_name(tag)} yet, passed over (still being published?)")
            continue
        for platform in platforms:
            if len(chosen[platform]) >= keep:
                continue
            names = [PLATFORMS[platform].format(version=version, abi=abi) for abi in ABIS]
            missing = [name for name in names if name not in assets]
            if missing:
                raise RepoError(f"{tag} has its checksums but not {', '.join(missing)}")
            chosen[platform].append((version, release, names))
        if all(len(chosen[p]) >= keep for p in platforms):
            break
    for platform in platforms:
        if not chosen[platform]:
            raise RepoError(f"no complete stable release for {platform}")
    return chosen


# --- GitHub ----------------------------------------------------------------------------------


def github_token():
    token = os.environ.get("GITHUB_TOKEN") or os.environ.get("GH_TOKEN")
    if token:
        return token
    try:
        return subprocess.run(
            ["gh", "auth", "token"], capture_output=True, text=True, check=True
        ).stdout.strip()
    except (OSError, subprocess.CalledProcessError):
        return None


def github_get(url, accept="application/vnd.github+json"):
    headers = {"Accept": accept, "User-Agent": "ephyra-fdroid-repo"}
    token = github_token()
    if token:
        headers["Authorization"] = f"Bearer {token}"
    with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=120) as r:
        return r.read()


def fetch_releases():
    releases, page = [], 1
    while True:
        url = f"https://api.github.com/repos/{GITHUB_REPO}/releases?per_page=100&page={page}"
        batch = json.loads(github_get(url))
        releases += batch
        if len(batch) < 100:
            return releases
        page += 1


def download(asset, target):
    """Downloads a release asset through the API (works for every repository visibility)."""
    tmp = target.with_suffix(target.suffix + ".part")
    headers = {"Accept": "application/octet-stream", "User-Agent": "ephyra-fdroid-repo"}
    token = github_token()
    if token:
        headers["Authorization"] = f"Bearer {token}"
    request = urllib.request.Request(asset["url"], headers=headers)
    with urllib.request.urlopen(request, timeout=600) as r, open(tmp, "wb") as f:
        shutil.copyfileobj(r, f, 1 << 20)
    tmp.replace(target)


# --- Checking the APKs -----------------------------------------------------------------------


def sha256(path):
    digest = hashlib.sha256()
    with open(path, "rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def parse_sums(text):
    sums = {}
    for line in text.splitlines():
        parts = line.split()
        if len(parts) == 2:
            sums[parts[1].lstrip("*")] = parts[0].lower()
    return sums


def build_tool(name):
    home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if not home:
        raise RepoError("ANDROID_HOME is not set: apksigner and aapt2 come from build-tools")
    tools = sorted(
        (Path(home) / "build-tools").iterdir(),
        key=lambda p: [int(x) if x.isdigit() else 0 for x in re.split(r"[.-]", p.name)],
    )
    for folder in reversed(tools):
        for candidate in (name, f"{name}.bat", f"{name}.exe"):
            if (folder / candidate).exists():
                return str(folder / candidate)
    raise RepoError(f"no {name} in {home}/build-tools")


def run(cmd, **kwargs):
    result = subprocess.run(cmd, capture_output=True, text=True, **kwargs)
    if result.returncode != 0:
        raise RepoError(f"{Path(cmd[0]).name} failed: {result.stderr.strip() or result.stdout.strip()}")
    return result.stdout


def parse_badging(text):
    package = re.search(r"^package: name='([^']+)' versionCode='(\d+)' versionName='([^']+)'", text, re.M)
    native = re.search(r"^native-code: (.*)$", text, re.M)
    return {
        "package": package.group(1) if package else None,
        "code": int(package.group(2)) if package else None,
        "name": package.group(3) if package else None,
        "abis": re.findall(r"'([^']+)'", native.group(1)) if native else [],
        "leanback": bool(re.search(r"^\s*uses-feature: name='android.software.leanback'", text, re.M)),
    }


def check_apk(path, platform, version, abi):
    """Raises unless the APK is the release's: certificate, package, version, ABI, platform."""
    certs = set(re.findall(r"certificate SHA-256 digest: ([0-9a-f]{64})",
                           run([build_tool("apksigner"), "verify", "--print-certs", str(path)])))
    if certs != {APK_CERT}:
        raise RepoError(f"{path.name}: signed by {sorted(certs) or 'nothing'}, not {APK_CERT}")
    badging = parse_badging(run([build_tool("aapt2"), "dump", "badging", str(path)]))
    expected = {
        "package": APP_ID,
        "code": version_code(version, platform),
        "name": version,
        "abis": [abi],
        "leanback": platform == "tv",
    }
    for key, value in expected.items():
        if badging[key] != value:
            raise RepoError(f"{path.name}: {key} is {badging[key]!r}, expected {value!r}")


def fetch_apks(chosen, cache):
    """Downloads (or reuses from the cache) and checks every chosen APK. Returns their paths."""
    cache.mkdir(parents=True, exist_ok=True)
    paths, sums_by_tag = [], {}
    for platform, entries in chosen.items():
        for version, release, names in entries:
            tag = release["tag_name"]
            assets = {asset["name"]: asset for asset in release["assets"]}
            if tag not in sums_by_tag:
                sums_path = cache / sums_name(tag)
                download(assets[sums_name(tag)], sums_path)
                sums_by_tag[tag] = parse_sums(sums_path.read_text())
            sums = sums_by_tag[tag]
            for abi, name in zip(ABIS, names):
                if name not in sums:
                    raise RepoError(f"{sums_name(tag)} has no line for {name}")
                target = cache / name
                if not target.exists() or sha256(target) != sums[name]:
                    log(f"download {name}")
                    download(assets[name], target)
                if sha256(target) != sums[name]:
                    raise RepoError(f"{name}: SHA-256 differs from {sums_name(tag)}")
                check_apk(target, platform, version, abi)
                log(f"ok {name}")
                paths.append(target)
    # The cache is kept between runs (actions/cache): drop what is no longer chosen.
    keep = {p.name for p in paths} | {sums_name(tag) for tag in sums_by_tag}
    for stale in cache.iterdir():
        if stale.is_file() and stale.name not in keep:
            stale.unlink()
    return paths


# --- The repository --------------------------------------------------------------------------

APP_METADATA = """\
Categories:
  - Multimedia
  - Online Media Player
License: GPL-3.0-only
AuthorName: Midas van Oene
WebSite: https://midasvo.nl/ephyra/
SourceCode: https://github.com/midasvo/ephyra
IssueTracker: https://github.com/midasvo/ephyra/issues
Changelog: https://github.com/midasvo/ephyra/blob/main/CHANGELOG.md
AutoName: Ephyra
"""

REPO_DESCRIPTION = (
    "Ephyra's own repository, kept by the Ephyra project. It has the stable libre builds "
    "(no Google code, so no Google Cast) of the latest two releases, the same APKs as on GitHub. "
    "Guide: https://midasvo.nl/ephyra/guide/install/"
)


def write_config(work, keystore, alias):
    config = {
        "repo_url": REPO_URL,
        "repo_name": "Ephyra",
        "repo_description": REPO_DESCRIPTION,
        "repo_icon": "icon.png",
        "archive_older": 0,
        "keystore": str(keystore),
        "repo_keyalias": alias,
        "keystorepass": {"env": "FDROID_REPO_KEYSTORE_PASSWORD"},
        "keypass": {"env": "FDROID_REPO_KEYSTORE_PASSWORD"},
        "make_current_version_link": False,
        # fdroidserver looks for apksigner itself, but misses apksigner.bat on Windows; without
        # it it falls back to jarsigner, which rejects APKs that have no v1 signature.
        "apksigner": build_tool("apksigner"),
    }
    # JSON is YAML; fdroidserver reads the passwords from the environment ({env: NAME}).
    (work / "config.yml").write_text(json.dumps(config, indent=2) + "\n")
    if os.name != "nt":
        os.chmod(work / "config.yml", 0o600)


def throwaway_key(folder):
    keystore = folder / "throwaway.p12"
    password = "throwaway-" + os.urandom(8).hex()
    run(["keytool", "-genkeypair", "-storetype", "PKCS12", "-keystore", str(keystore),
         "-alias", "throwaway", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2",
         "-dname", "CN=Ephyra dry run", "-storepass", password, "-keypass", password])
    os.environ["FDROID_REPO_KEYSTORE_PASSWORD"] = password
    return keystore, "throwaway"


def cert_fingerprint(keystore, alias):
    der = subprocess.run(
        ["keytool", "-exportcert", "-keystore", str(keystore), "-alias", alias,
         "-storepass:env", "FDROID_REPO_KEYSTORE_PASSWORD"],
        capture_output=True, check=True,
    ).stdout
    return hashlib.sha256(der).hexdigest().upper()


def fdroid_command():
    """`fdroid` on the PATH, or next to this Python (a virtual environment that is not activated)."""
    return (shutil.which("fdroid") or shutil.which("fdroid", path=str(Path(sys.executable).parent))
            or "fdroid")


def make_repo(work, apks):
    (work / "repo/icons").mkdir(parents=True)
    (work / "metadata").mkdir()
    shutil.copyfile(FASTLANE / "images/icon.png", work / "repo/icons/icon.png")
    shutil.copyfile(FASTLANE / "images/icon.png", work / "icon.png")
    (work / "metadata" / f"{APP_ID}.yml").write_text(APP_METADATA)
    # fdroidserver reads the store listing from metadata/<appid>/<locale>/ in the fastlane layout.
    listing = work / "metadata" / APP_ID / "en-US"
    shutil.copytree(FASTLANE, listing)
    for apk in apks:
        shutil.copyfile(apk, work / "repo" / apk.name)
    log("fdroid update")
    result = subprocess.run([fdroid_command(), "update", "--pretty"], cwd=work, text=True,
                            capture_output=True)
    sys.stdout.write(result.stdout + result.stderr)
    if result.returncode != 0:
        raise RepoError("fdroid update failed")


def check_abi_order(versions):
    """Checks that, per versionCode, the 64-bit ARM APK comes before the 32-bit one in the index.

    All ABIs of one release share a versionCode. The F-Droid client sorts by versionCode and takes
    the first compatible APK in index order, which fdroidserver keeps from the file names. An arm64
    phone also runs armeabi-v7a, so the order decides which one it installs.
    """
    seen = {}
    for entry in versions.values():
        manifest = entry["manifest"]
        seen.setdefault(manifest["versionCode"], []).extend(manifest.get("nativecode") or [])
    for code, abis in seen.items():
        if "arm64-v8a" in abis and "armeabi-v7a" in abis and abis.index("armeabi-v7a") < abis.index("arm64-v8a"):
            raise RepoError(
                f"versionCode {code}: armeabi-v7a comes before arm64-v8a in the index, "
                "so F-Droid would install the 32-bit build on 64-bit phones"
            )


def verify_repo(repo, apks, keystore_fingerprint, expect_fingerprint):
    """Checks the generated index against the APKs that went in, and the index's signature."""
    index = json.loads((repo / "index-v2.json").read_text())
    versions = index["packages"][APP_ID]["versions"]
    listed = {}
    for entry in versions.values():
        name = entry["file"]["name"].lstrip("/")
        listed[name] = entry["file"]["sha256"]
    wanted = {apk.name: sha256(apk) for apk in apks}
    if set(listed) != set(wanted):
        raise RepoError(f"the index lists {sorted(listed)}, expected {sorted(wanted)}")
    for name, digest in listed.items():
        path = repo / name
        if not path.exists() or sha256(path) != digest or digest != wanted[name]:
            raise RepoError(f"{name}: missing, or its hash differs from the index")
    others = [p.name for p in repo.glob("*.apk") if p.name not in wanted]
    if others:
        raise RepoError(f"unexpected APKs in the repository: {others}")
    check_abi_order(versions)
    with zipfile.ZipFile(repo / "entry.jar") as jar:
        if "entry.json" not in jar.namelist():
            raise RepoError("entry.jar has no entry.json")
    if expect_fingerprint and keystore_fingerprint != REPO_FINGERPRINT:
        raise RepoError(
            f"the repository key's fingerprint is {keystore_fingerprint}, expected {REPO_FINGERPRINT}: "
            "a different key would make every client refuse the index"
        )
    return len(versions)


def summary(lines):
    path = os.environ.get("GITHUB_STEP_SUMMARY")
    text = "\n".join(lines) + "\n"
    log(text)
    if path:
        with open(path, "a", encoding="utf-8") as f:
            f.write(text)


def build(out, cache, platforms, keep, use_throwaway_key, releases=None, skip_tags=()):
    releases = releases if releases is not None else fetch_releases()
    chosen = select(releases, platforms, keep, skip_tags)
    for platform, entries in chosen.items():
        log(f"{platform}: {', '.join('v' + v for v, _, _ in entries)}")
    apks = fetch_apks(chosen, cache)

    with tempfile.TemporaryDirectory(prefix="fdroid-repo-") as tmp:
        work = Path(tmp)
        if use_throwaway_key:
            keystore, alias = throwaway_key(work)
        else:
            path = os.environ.get("FDROID_REPO_KEYSTORE")
            alias = os.environ.get("FDROID_REPO_KEY_ALIAS")
            if not path or not alias or not os.environ.get("FDROID_REPO_KEYSTORE_PASSWORD"):
                raise RepoError("FDROID_REPO_KEYSTORE, FDROID_REPO_KEYSTORE_PASSWORD and "
                                "FDROID_REPO_KEY_ALIAS must be set (or use --throwaway-key)")
            keystore = Path(path).resolve()
        fingerprint = cert_fingerprint(keystore, alias)
        if not use_throwaway_key and fingerprint != REPO_FINGERPRINT:
            raise RepoError(f"the keystore's certificate is {fingerprint}, expected {REPO_FINGERPRINT}")
        write_config(work, keystore, alias)
        make_repo(work, apks)
        count = verify_repo(work / "repo", apks, fingerprint, not use_throwaway_key)

        target = out / "repo"
        if target.exists():
            shutil.rmtree(target)
        out.mkdir(parents=True, exist_ok=True)
        shutil.copytree(work / "repo", target)

    size = sum(p.stat().st_size for p in target.rglob("*") if p.is_file())
    lines = ["### F-Droid repository", "",
             f"`{REPO_URL}?fingerprint={fingerprint}`" + (" (throwaway key)" if use_throwaway_key else ""),
             "", "| Platform | Versions | APKs |", "|---|---|---|"]
    for platform, entries in chosen.items():
        lines.append(f"| {platform} | {', '.join('v' + v for v, _, _ in entries)} | "
                     f"{sum(len(n) for _, _, n in entries)} |")
    lines += ["", f"{count} files in the index, {size / 1e6:.0f} MB."]
    summary(lines)


def check_live(version):
    """Fails unless the published index has an APK with this versionName."""
    request = urllib.request.Request(f"{REPO_URL}/index-v2.json",
                                     headers={"User-Agent": "ephyra-fdroid-repo"})
    try:
        with urllib.request.urlopen(request, timeout=60) as r:
            index = json.load(r)
    except (OSError, ValueError) as error:  # HTTP and network errors; not JSON
        raise RepoError(f"{REPO_URL}/index-v2.json: {error}") from error
    versions = index.get("packages", {}).get(APP_ID, {}).get("versions", {}).values()
    names = sorted({v.get("manifest", {}).get("versionName") for v in versions} - {None})
    log(f"{REPO_URL}: {', '.join(names)}")
    if version not in names:
        raise RepoError(f"the published repository has no {version} yet: check the Pages run")


def check_size(site, limit):
    total = sum(p.stat().st_size for p in Path(site).rglob("*") if p.is_file())
    fdroid = Path(site) / "fdroid"
    repo = sum(p.stat().st_size for p in fdroid.rglob("*") if p.is_file()) if fdroid.exists() else 0
    lines = ["### Site size", "",
             f"{total / 1e6:.0f} MB of {limit / 1e6:.0f} MB "
             f"({(limit - total) / 1e6:.0f} MB left); the F-Droid repository is {repo / 1e6:.0f} MB of it."]
    summary(lines)
    if total > limit:
        raise RepoError(
            f"the site is {total / 1e6:.0f} MB, over the {limit / 1e6:.0f} MB GitHub Pages allows. "
            "Keep fewer releases or platforms in the F-Droid repository (docs/areas/releases.md)."
        )


def main():
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("out", nargs="?", type=Path, help="folder that gets repo/")
    parser.add_argument("--cache", type=Path, default=Path(".fdroid-apk-cache"))
    parser.add_argument("--platforms", default="phone,tv")
    parser.add_argument("--keep", type=int, default=2)
    parser.add_argument("--throwaway-key", action="store_true")
    parser.add_argument("--releases-json", type=Path, help="use this release list (tests)")
    parser.add_argument("--skip-tags", default="", help="comma-separated tags to leave out")
    parser.add_argument("--check-live", metavar="X.Y.Z")
    parser.add_argument("--check-size", type=Path, metavar="SITE")
    parser.add_argument("--limit", type=int, default=SIZE_LIMIT)
    args = parser.parse_args()
    try:
        if args.check_size:
            check_size(args.check_size, args.limit)
            return
        if args.check_live:
            check_live(args.check_live)
            return
        if not args.out:
            parser.error("OUT is required")
        platforms = [p.strip() for p in args.platforms.split(",") if p.strip()]
        unknown = [p for p in platforms if p not in PLATFORMS]
        if unknown or not platforms:
            parser.error(f"platforms are {', '.join(PLATFORMS)}, not {', '.join(unknown) or 'none'}")
        releases = json.loads(args.releases_json.read_text()) if args.releases_json else None
        # "2.12.0" means the tag v2.12.0.
        skip = {t if t.startswith("v") else f"v{t}"
                for t in (t.strip() for t in args.skip_tags.split(",")) if t}
        build(args.out, args.cache, platforms, args.keep, args.throwaway_key, releases, skip)
    except RepoError as error:
        print(f"::error::{error}", file=sys.stderr)
        sys.exit(1)


if __name__ == "__main__":
    main()
