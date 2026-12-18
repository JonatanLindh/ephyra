"""Tests of the release selection of build.py (no network, no Android SDK).

    python3 -m unittest discover -s .github/scripts/fdroid-repo
"""

import tempfile
import unittest
from pathlib import Path

import build
from build import ABIS, PLATFORMS, RepoError, select


def release(tag, platforms=("phone", "tv"), sums=True, drop=(), draft=False, prerelease=False):
    version = tag[1:]
    names = [PLATFORMS[p].format(version=version, abi=abi) for p in platforms for abi in ABIS]
    names += [f"ephyra-v{version}-proprietary-{abi}.apk" for abi in ABIS]
    names.append(f"ephyra-{tag}-mapping.txt")
    if sums:
        names.append(f"ephyra-{tag}-sha256sums.txt")
    return {
        "tag_name": tag,
        "draft": draft,
        "prerelease": prerelease,
        "assets": [{"name": n} for n in names if n not in drop],
    }


def versions(chosen, platform):
    return [version for version, _, _ in chosen[platform]]


class SelectTest(unittest.TestCase):
    def setUp(self):
        build.log = lambda message: None

    def test_keeps_the_two_newest_stable_releases(self):
        releases = [
            release("v2.12.1-beta.600", prerelease=True),
            release("v2.9.2"),
            release("v2.11.0"),
            release("v2.11.1"),
            release("v2.10.0"),
        ]
        chosen = select(releases, ["phone"], 2)
        self.assertEqual(versions(chosen, "phone"), ["2.11.1", "2.11.0"])

    def test_three_stable_releases_and_a_newer_beta(self):
        releases = [release("v2.12.0-beta.1", prerelease=True), release("v2.10.0"),
                    release("v2.11.0"), release("v2.11.1")]
        chosen = select(releases, ["phone", "tv"], 2)
        self.assertEqual(versions(chosen, "phone"), ["2.11.1", "2.11.0"])
        self.assertEqual(versions(chosen, "tv"), ["2.11.1", "2.11.0"])
        # The same input gives the same choice.
        self.assertEqual(select(releases, ["phone", "tv"], 2), chosen)

    def test_semantic_order_not_text_order(self):
        chosen = select([release("v2.9.0"), release("v2.10.0"), release("v2.8.0")], ["phone"], 2)
        self.assertEqual(versions(chosen, "phone"), ["2.10.0", "2.9.0"])

    def test_skips_drafts_prereleases_and_other_tags(self):
        releases = [
            release("v2.12.0", draft=True),
            release("v2.12.0-beta.3", prerelease=True),
            release("v2.11.5", prerelease=True),
            release("v1.2.0-ce.4"),
            release("v1.0.2"),
            release("v2.11.1"),
        ]
        chosen = select(releases, ["phone"], 2)
        self.assertEqual(versions(chosen, "phone"), ["2.11.1"])

    def test_release_still_being_published_is_passed_over(self):
        releases = [release("v2.12.0", sums=False), release("v2.11.1"), release("v2.11.0")]
        chosen = select(releases, ["phone"], 2)
        self.assertEqual(versions(chosen, "phone"), ["2.11.1", "2.11.0"])

    def test_missing_apk_is_an_error(self):
        releases = [release("v2.12.0", drop=["ephyra-v2.12.0-libre-x86.apk"]), release("v2.11.1")]
        with self.assertRaisesRegex(RepoError, "libre-x86.apk"):
            select(releases, ["phone"], 2)

    def test_tv_apks_do_not_count_for_the_phone(self):
        # A release with only TV APKs is not complete for the phone.
        releases = [release("v2.12.0", platforms=("tv",)), release("v2.11.1")]
        with self.assertRaisesRegex(RepoError, "libre-arm64-v8a.apk"):
            select(releases, ["phone"], 2)
        chosen = select(releases, ["tv"], 2)
        self.assertEqual(versions(chosen, "tv"), ["2.12.0", "2.11.1"])

    def test_chooses_exact_names(self):
        chosen = select([release("v2.11.1")], ["phone"], 2)
        self.assertEqual(chosen["phone"][0][2], [f"ephyra-v2.11.1-libre-{abi}.apk" for abi in ABIS])

    def test_skipped_tag_is_left_out(self):
        releases = [release("v2.12.0", drop=["ephyra-v2.12.0-libre-x86.apk"]), release("v2.12.1"),
                    release("v2.11.1")]
        chosen = select(releases, ["phone"], 2, skip_tags={"v2.12.0"})
        self.assertEqual(versions(chosen, "phone"), ["2.12.1", "2.11.1"])

    def test_no_release_is_an_error(self):
        with self.assertRaises(RepoError):
            select([release("v2.12.0-beta.1", prerelease=True)], ["phone"], 2)


class VersionCodeTest(unittest.TestCase):
    def test_codes(self):
        self.assertEqual(build.version_code("2.11.1", "phone"), 2110100)
        self.assertEqual(build.version_code("2.11.1", "tv"), 2110101)


class BadgingTest(unittest.TestCase):
    def test_parse(self):
        text = (
            "package: name='nl.midasvo.findroid.ce' versionCode='2110101' versionName='2.11.1' "
            "platformBuildVersionName='17'\n"
            "  uses-feature: name='android.software.leanback'\n"
            "native-code: 'x86'\n"
        )
        self.assertEqual(
            build.parse_badging(text),
            {"package": "nl.midasvo.findroid.ce", "code": 2110101, "name": "2.11.1",
             "abis": ["x86"], "leanback": True},
        )

    def test_not_required_leanback_is_not_tv(self):
        text = ("package: name='a' versionCode='1' versionName='1'\n"
                "  uses-feature-not-required: name='android.software.leanback'\n")
        self.assertFalse(build.parse_badging(text)["leanback"])


class SumsTest(unittest.TestCase):
    def test_parse(self):
        self.assertEqual(build.parse_sums("ABC  a.apk\ndef *b.apk\n\n"), {"a.apk": "abc", "b.apk": "def"})


class AbiOrderTest(unittest.TestCase):
    @staticmethod
    def versions(*entries):
        return {str(i): {"manifest": {"versionCode": code, "nativecode": [abi]}} for i, (code, abi) in enumerate(entries)}

    def test_arm64_first_passes(self):
        build.check_abi_order(self.versions((2, "arm64-v8a"), (2, "armeabi-v7a"), (2, "x86"), (1, "arm64-v8a"), (1, "armeabi-v7a"), (3, "armeabi-v7a")))

    def test_armeabi_first_fails(self):
        with self.assertRaises(build.RepoError):
            build.check_abi_order(self.versions((2, "armeabi-v7a"), (2, "arm64-v8a")))


class SizeTest(unittest.TestCase):
    def test_over_the_limit_fails(self):
        with tempfile.TemporaryDirectory() as tmp:
            Path(tmp, "fdroid/repo").mkdir(parents=True)
            Path(tmp, "fdroid/repo/a.apk").write_bytes(b"x" * 100)
            Path(tmp, "index.html").write_bytes(b"x" * 10)
            build.summary = lambda lines: None
            build.check_size(tmp, 200)
            with self.assertRaisesRegex(RepoError, "over the"):
                build.check_size(tmp, 50)


if __name__ == "__main__":
    unittest.main()
