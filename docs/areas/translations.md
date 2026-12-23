# Translations

Status: 527 CE-only keys (518 strings, 9 plurals) translated across 41 languages in six modules; verified by `check-translations.py` in CI.

## Start here

- Follow [`.claude/skills/translate-strings/SKILL.md`](../../.claude/skills/translate-strings/SKILL.md) whenever a PR adds, edits, or removes user-facing strings or plurals (the skill lists all 41 supported language codes).
- Put new or edited English CE strings in `<module>/src/main/res/values/strings.xml` and their translations in `<module>/src/main/res/values-<lang>/strings_ce.xml`. Never edit upstream's `values-<lang>/strings.xml` files.
- Six modules currently carry `strings.xml` and `strings_ce.xml`: `core`, `downloads`, `modes/film`, `player/local`, `settings`, and `setup`.
- Before translating a new sentence or updating an existing one, read neighbouring entries in that language's `strings_ce.xml` (and `strings.xml`) so register (form of address) and recurring nouns match (#1021).
- Check completeness fast: `python3 .claude/skills/translate-strings/scripts/check-translations.py` (requires `upstream/main` fetched).

## What it does

Upstream Findroid's translations come from Weblate into `<module>/src/main/res/values-<lang>/strings.xml` during upstream syncs. Because CE adds features and settings that upstream does not have, Ephyra keeps all CE-only translations in separate `strings_ce.xml` files inside each `values-<lang>/` resource directory (#106, #110). Android merges all XML resource files in a `values-<lang>/` folder at build time, so isolating CE strings in `strings_ce.xml` prevents merge conflicts with Weblate commits while keeping code references (`R.string.*`, `R.plurals.*`) unchanged.

All 41 `values-<lang>` translation folders are in the phone app's language picker: [`locales_config.xml`](../../core/src/main/res/xml/locales_config.xml) (wired in [`app/phone/src/main/AndroidManifest.xml`](../../app/phone/src/main/AndroidManifest.xml)) lists 42 locales, `en` from `values/` plus the 41 translated ones (#1261; until then 13 of them could only be reached through the device's language). The picker is a list of the app's own on the Language settings page (`SettingsAppLanguageCard`, `SettingsAppLanguageDialog`, Android 13 and up, #1275): "System default", then every locale of the file under its own name, set through `LocaleManager`. Android's per-app language page reads the same file, but leaves out a language the system image has no translation of (Esperanto on an API 34 emulator), which is why the app sends the user there only when it cannot read its own locale config. The TV app has no language setting: its manifest has no `localeConfig` and its settings do not draw the row, so it follows the device's language.

Branding and variant names stay separated from Weblate keys:
- `app_name` is marked `translatable="false"` in [`core/src/main/res/values/strings.xml`](../../core/src/main/res/values/strings.xml) (`Ephyra`), [`core/src/debug/res/values/strings.xml`](../../core/src/debug/res/values/strings.xml) (`Ephyra Debug`), and [`core/src/staging/res/values/strings.xml`](../../core/src/staging/res/values/strings.xml) (`Ephyra Beta`).
- Where upstream text names "Findroid" or uses wording CE intentionally replaces (for example `ce_welcome`, `ce_welcome_text`, `ce_permission_local_network_rationale`, `ce_delete_download_message`, `ce_continue_watching`), CE adds a `ce_` key in `strings_ce.xml` and points the UI at it, leaving upstream's key intact for Weblate syncs.
- Option label arrays in [`settings/src/main/res/values/string_arrays.xml`](../../settings/src/main/res/values/string_arrays.xml) and [`core/src/main/res/values/string_arrays.xml`](../../core/src/main/res/values/string_arrays.xml) reference `@string/<key>` items, so translating the referenced `<string>` translates the array; technical value arrays carry `translatable="false"` and are never translated.

## Where the code is

| Path | What |
|---|---|
| [`.claude/skills/translate-strings/SKILL.md`](../../.claude/skills/translate-strings/SKILL.md) | Translation procedure, rules, and the canonical list of 41 supported languages |
| [`.claude/skills/translate-strings/scripts/check-translations.py`](../../.claude/skills/translate-strings/scripts/check-translations.py) | Verifies every CE-only `<string>` and `<plurals>` across all 41 languages, simple `<string>` placeholders in direct `child.text` such as `%s`, `%d`, and `%1$s` (not `<plurals>` placeholders, not flag, width, or precision formats such as `%1$02d`, `%.1f`, or `%05d`, and not placeholders inside or after inline markup such as `<b>%1$s</b>`), and CLDR plural quantities |
| [`.claude/skills/translate-strings/scripts/fill-translations.py`](../../.claude/skills/translate-strings/scripts/fill-translations.py) | For Findroid's own keys: the gap per language (`status`), the work list of one language (`missing <lang>`), removing fills Weblate has caught up with (`prune`) and the check of `strings_fill.xml` (`check`, run by `check-translations.py`) |
| [`core/src/main/res/xml/locales_config.xml`](../../core/src/main/res/xml/locales_config.xml) | The 42 locales shown in the in-app language picker (`en` plus the 41 translated locales; `check-translations.py` fails when it and `LANGUAGES` differ; referenced by [`app/phone/src/main/AndroidManifest.xml`](../../app/phone/src/main/AndroidManifest.xml)) |
| [`core/src/main/res/values/strings.xml`](../../core/src/main/res/values/strings.xml), [`core/src/debug/res/values/strings.xml`](../../core/src/debug/res/values/strings.xml), [`core/src/staging/res/values/strings.xml`](../../core/src/staging/res/values/strings.xml) | Core English strings and `app_name` per build type |
| [`settings/src/main/res/values/strings.xml`](../../settings/src/main/res/values/strings.xml), [`settings/src/main/res/values/string_arrays.xml`](../../settings/src/main/res/values/string_arrays.xml), [`core/src/main/res/values/string_arrays.xml`](../../core/src/main/res/values/string_arrays.xml) | Settings strings (largest CE string set) and `@string/` option arrays / `translatable="false"` value arrays |
| [`downloads/src/main/res/values/strings.xml`](../../downloads/src/main/res/values/strings.xml), [`modes/film/src/main/res/values/strings.xml`](../../modes/film/src/main/res/values/strings.xml), [`player/local/src/main/res/values/strings.xml`](../../player/local/src/main/res/values/strings.xml), [`setup/src/main/res/values/strings.xml`](../../setup/src/main/res/values/strings.xml) | English strings for the remaining modules with translations |
| `<module>/src/main/res/values-<lang>/strings_ce.xml` (e.g. [`core/src/main/res/values-nl/strings_ce.xml`](../../core/src/main/res/values-nl/strings_ce.xml)) | CE-only translations across all 41 languages for the 6 modules above |
| [`lint.xml`](../../lint.xml) | Disables `MissingTranslation` globally so gaps in upstream's Weblate files do not fail lint |
| [`.github/workflows/build.yaml`](../../.github/workflows/build.yaml) | Runs the `Verify CE translations` job on PRs and pushes to `main` |
| [`.claude/skills/upstream-sync/SKILL.md`](../../.claude/skills/upstream-sync/SKILL.md) | How `strings.xml` merges during upstream syncs and how duplicate keys in `strings_ce.xml` are resolved |

## Rules

- Follow [`.claude/skills/translate-strings/SKILL.md`](../../.claude/skills/translate-strings/SKILL.md) for the 41 target language codes and the translation rules.
- Never edit upstream's `values-<lang>/strings.xml` files. Add or edit English CE strings in `<module>/src/main/res/values/strings.xml` and translate them in `<module>/src/main/res/values-<lang>/strings_ce.xml` across all 41 languages. To change upstream wording, introduce a `ce_<name>` key in `strings_ce.xml` and point the code at it.
- Match the register and terms of the neighbouring strings (#1021): before translating a new sentence or revising an existing string, read the neighbouring strings in that language's `strings_ce.xml` and `strings.xml` so the form of address (for example informal vs formal: German `du`/`dein` rather than `Ihr`, Estonian `su`/`oled` rather than `teie`, Traditional Chinese omitting `您的`) and terms for recurring nouns ("device", "file", "limit") match the rest of the file.
- Keep every format specifier (`%s`, `%d`, `%1$s`, `%2$d`, …) in translated strings; escape `'` as `\'`, `"` as `\"`, and write `&` as `&amp;`. An unescaped `'` fails the check since [#1076](https://github.com/midasvo/ephyra/issues/1076): aapt refuses it with a misleading "Invalid unicode escape sequence". A script that writes the files can lose the backslash on the way (a heredoc, a Python string), so look at the file it wrote.
- A `<plurals>` entry has every CLDR quantity its language requires, as enforced by `PLURAL_REQUIRED_QUANTITIES` in [`check-translations.py`](../../.claude/skills/translate-strings/scripts/check-translations.py).
- For string arrays, translate the `<string>` keys referenced by label arrays; keep value arrays `translatable="false"` with the exact same item count and order as their label array.
- When an English CE string changes, update all 41 `strings_ce.xml` files. When an upstream sync adds a key that already exists in `strings_ce.xml`, delete that key from `strings_ce.xml` across all 41 languages so Weblate's translation takes over; when upstream removes or renames a key Ephyra still uses, preserve it as a `ce_` key in `strings_ce.xml`.
- CI: [`.github/workflows/build.yaml`](../../.github/workflows/build.yaml) excludes `docs/**` and `.claude/**` from builds, then re-includes `.claude/skills/translate-strings/**` so changes to the checker or skill still run `Verify CE translations`. `check-guides-follow.py` ignores `/res/values-<lang>/`, while edits to the counted paths indexed under `translations` in [`docs/areas.yaml`](../areas.yaml) (`core/src/main/res/values/strings.xml`, `settings/src/main/res/values/strings.xml`, `settings/src/main/res/values/string_arrays.xml`, `player/local/src/main/res/values/strings.xml`, `core/src/main/res/xml/locales_config.xml`, `.claude/skills/translate-strings/SKILL.md`, and `.claude/skills/translate-strings/scripts/check-translations.py`; the `values/strings.xml` files of `downloads`, `modes/film` and `setup` are not indexed) require updating or explaining the guide.
- A Findroid key that a language's `strings.xml` does not have is translated in `<module>/src/main/res/values-<lang>/strings_fill.xml` (#1260), never in `strings.xml` and never in `strings_ce.xml`. Weblate's translation wins: after an upstream sync, `fill-translations.py prune` removes every fill that `strings.xml` now has.

## How to test it

Fastest real command (compares every translatable `<string>` and `<plurals>` in `res/values/strings.xml` against `upstream/main` and verifies all 41 `strings_ce.xml` files):

```bash
git remote add upstream https://github.com/jarnedemeulemeester/findroid.git   # once
git fetch upstream main --no-tags   # once, or before checking against latest upstream
python3 .claude/skills/translate-strings/scripts/check-translations.py
```

On Windows, run `python` instead of `python3`.

If keys were added, renamed, or removed across modules or `string_arrays.xml`, compile or assemble so Android resource merging catches missing or duplicate resources:

```bash
./gradlew :app:phone:compileLibreDebugKotlin :app:tv:compileLibreDebugKotlin
./gradlew :app:phone:assembleLibreDebug
```

**What `check-translations.py` does NOT cover:**
- **Placeholders inside `<plurals>`, formatted `<string>` specifiers, and inline markup**: placeholder comparison (`extract_placeholders`) runs only on `<string>` entries using `child.text` and matches only simple placeholders (`%s`, `%d`, `%1$s`, …); `<plurals>` items check only key presence and required CLDR quantities, flag, width, or precision formats such as `%1$02d`, `%.1f`, or `%05d` are ignored by the regex, and `child.text` stops at inline tags so placeholders inside or after inline markup such as `<b>%1$s</b>` are missed. Missing or mismatched placeholders in those cases pass the check.
- **Stale translations after English edits**: it checks key existence, not whether the text in `strings_ce.xml` reflects a changed English source string.
- **Tone, register, and terminology consistency**: mismatched pronouns (such as `Ihr` vs `du` in #1021) or inconsistent nouns pass the script unnoticed.
- **UI truncation and RTL layout**: narrow labels (such as the ~128 dp download status column in #113) and right-to-left rendering (`ar`, `iw`) require checking on an emulator or device.
- **`string_arrays.xml` and `translatable="false"` entries**: `check-translations.py` reads only `strings.xml` and ignores `translatable="false"` items, so broken `@string/` references or mismatched array lengths only surface in Gradle resource merging or code review.
- **Unused CE keys and upstream translation gaps**: the script does not flag unreferenced keys, and gaps in upstream's `values-<lang>/strings.xml` are intentionally ignored (`MissingTranslation` in [`lint.xml`](../../lint.xml)).
- **Android Lint MissingQuantity warnings**: `PLURAL_REQUIRED_QUANTITIES` intentionally omits unused forms (`one` in `az`/`tr`, `two` in `iw`, fractional `many` in `cs-rCZ`/`sk`; see [`docs/audit/static-checks.md`](../audit/static-checks.md)).

## Before a PR

```bash
python3 .claude/skills/translate-strings/scripts/check-translations.py
./gradlew :app:phone:compileLibreDebugKotlin :app:tv:compileLibreDebugKotlin
python3 .claude/skills/start-work/scripts/check-docs.py
```

Commit your changes before running `check-guides-follow.py` (and re-run it after any new commit): it compares `origin/main...HEAD` and ignores staged or unstaged edits. If the PR uses a `Docs: no change needed — <reason>` explanation in its description, pass the description with `--body FILE`, `--body-text TEXT`, or `--pr NUMBER` so the local check can read it:

```bash
python3 .claude/skills/start-work/scripts/check-guides-follow.py
# Or when checking with a PR description containing "Docs: no change needed — <reason>":
python3 .claude/skills/start-work/scripts/check-guides-follow.py --body FILE
python3 .claude/skills/start-work/scripts/check-guides-follow.py --body-text "Docs: no change needed — <reason>"
python3 .claude/skills/start-work/scripts/check-guides-follow.py --pr NUMBER
```

- Verify that every edited English string had all 41 `strings_ce.xml` files updated and that new sentences match neighbouring address forms and terminology.
- For any added or edited `<plurals>` entry, or any `<string>` entry using flag, width, or precision formats (such as `%1$02d`, `%.1f`, or `%05d`) or inline markup (such as `<b>%1$s</b>`, including text after the markup), compare placeholders in each language's `strings_ce.xml` against the English source (`check-translations.py` validates only simple placeholders in `<string>` direct `child.text`).
- When layout, wrapping, or directionality is affected, inspect the screen on an emulator in at least one LTR locale (such as `nl`) and one RTL locale (`ar` or `iw`).

## Decisions and history

- [#106](https://github.com/midasvo/ephyra/issues/106), [#110](https://github.com/midasvo/ephyra/pull/110): isolated CE-only strings into `<module>/src/main/res/values-<lang>/strings_ce.xml` across all 36 `values-*` folders (more than the 26 locales in `locales_config.xml`: `en` plus 25 translated), added `.claude/skills/translate-strings/` and `check-translations.py` diffing against `upstream/main` instead of enabling `MissingTranslation`, and wired the CI check into `build.yaml`.
- [#113](https://github.com/midasvo/ephyra/pull/113): shortened `download_time_left_under_minute` and `download_time_left_hours` across all 36 languages so download rows fit within ~128 dp after English was shortened in #111.
- [#553](https://github.com/midasvo/ephyra/pull/553) (closing #399, #400, #401, #402, #403, #414): introduced `player_backend_names` (`translatable="false"`), `ce_` overrides (`ce_media_segments_auto_skip_pip`, `ce_media_segments_auto_skip_always`, `ce_delete_download_message`, `ce_continue_watching`), pluralized number settings (`ce_episodes_count`, `ce_days_count`, `ce_number_no_limit`, `ce_number_off`), RTL arrow mirroring with `TextDirection.Content`, locale-aware `FormatStyle.MEDIUM` dates, and added `modes/film` to `check-translations.py`.
- [#844](https://github.com/midasvo/ephyra/pull/844) and upstream syncs: shared `**/res/values*/strings.xml` take the three-way merge result while Kotlin stays on Ephyra's side; key collisions with upstream are deleted from `strings_ce.xml` (`.claude/skills/upstream-sync/SKILL.md`).
- [#1021](https://github.com/midasvo/ephyra/pull/1021) (refs #1016): updated `ce_pref_player_quality_wifi_summary` and `ce_pref_player_quality_mobile_summary` across all 36 languages, then corrected formal address drift in `de` (`Ihr` → `dein`), `et` (`teie` → `su`), and `zh-rTW` (removing `您的`) to match neighbouring strings.
- [#1260](https://github.com/midasvo/ephyra/issues/1260): Findroid's translations are incomplete in most languages (289 shared keys; on 2026-12-21 nine languages had fewer than 40% of them), so Ephyra fills the gaps in a file of its own, `strings_fill.xml`. A third file was chosen over putting the keys in `strings_ce.xml` so that `prune` can tell a fill from a CE string and remove it when Weblate has the key. The first round filled 2,846 strings in 32 languages; `fill-translations.py check --complete` passed then. CI does not run `--complete`: a string Findroid adds may stay English until the pull request after the sync fills it.
- [#1261](https://github.com/midasvo/ephyra/issues/1261): added the 13 translated languages that the picker lacked (`ar`, `az`, `ca`, `da`, `eo`, `et`, `fi`, `hi`, `in`, `ja`, `nb`, `nn`, `tr`) to `locales_config.xml`, and the check that keeps the file and `LANGUAGES` the same. Indonesian is listed as `in`, like Hebrew's `iw`: the resource folders use the old codes. Android's page shows only the languages the system image has: on an API 34 emulator Esperanto is not offered, and `pt-BR`, `es-MX` and `es-419` are regions under Português and Español.
- [#1275](https://github.com/midasvo/ephyra/issues/1275): the App language row opens a list of the app's own instead of Android's page, so Esperanto can be chosen. `appLanguageOptions` names and sorts the locales that `LocaleConfig` reads from `locales_config.xml`; `selectedAppLanguage` finds the row for a choice made on Android's page, which carries a region (`nb-NO`). The row is still disabled below Android 13.

## Pitfalls

- **Register and terminology drift across languages (#1021).** Translating a string in isolation can introduce formal address (`Ihr`, `teie`, `您的`) or inconsistent nouns ("device", "file", "limit") compared with adjacent rows on the same screen. Always check neighbouring strings in each language's `strings_ce.xml` and `strings.xml`.
- **Changing English without updating `strings_ce.xml`.** `check-translations.py` passes as long as the key exists (and, for `<string>` entries only, with matching simple placeholders in `child.text`; `<plurals>` placeholders, flag, width, or precision formats such as `%1$02d`, `%.1f`, or `%05d`, and placeholders inside or after inline markup such as `<b>%1$s</b>` are not checked), so stale translations and broken placeholders in those cases silently stay behind unless every language file is updated and checked too.
- **Editing upstream's `values-<lang>/strings.xml` directly.** Weblate commits overwrite or conflict with direct edits during upstream syncs; use a `ce_` key in `strings_ce.xml` instead.
- **A fill that Weblate caught up with.** Once a sync brings Findroid's translation of a key that is in `strings_fill.xml`, AAPT fails on a duplicate resource and `check-translations.py` names the key. Run `fill-translations.py prune`; do not remove the key from upstream's `strings.xml`.
- **Duplicate resource failure after an upstream sync.** When upstream adds a key that Ephyra already has in `strings_ce.xml`, AAPT fails on duplicate resources; remove the key from all 41 `strings_ce.xml` files.
- **Adding a language without the picker.** A new `values-<lang>` folder works through the device's language at once, so a missing line in [`locales_config.xml`](../../core/src/main/res/xml/locales_config.xml) is easy to overlook; 13 languages were absent from it until #1261. `check-translations.py` now fails when a language in `LANGUAGES` is not listed there, or a listed locale is not in `LANGUAGES`. A folder's picker name is its name with `-r` as `-` (`pt-rBR` is `pt-BR`), except `cs-rCZ` (`cs`) and `b+es+419` (`es-419`).
- **Running `check-translations.py` without `upstream/main`.** Without an up-to-date `upstream/main` ref (`git fetch upstream main --no-tags`), CE-only detection against Findroid cannot tell upstream keys from CE keys. `check-translations.py` also still lists `data` in `MODULES`, though `data` currently has no `res/values/strings.xml` and is skipped cleanly.
- **Narrow layouts and RTL clipping (#113, #553).** Translated text in German, Finnish, Portuguese, or Slavic languages is often longer than English; short status fields and RTL screens need visual checks on an emulator.
