---
name: translate-strings
description: >-
  Translate CE-only strings into all 48 supported languages and verify translation completeness.
  Use this skill whenever a PR adds or modifies user-facing strings or plurals in Ephyra (the midasvo/ephyra repo).
---

# Translate Strings Skill

Ephyra (formerly Findroid CE) adds strings and plurals that do not exist in upstream Findroid.
Upstream's translations come from Weblate into `values-<lang>/strings.xml`.
To avoid merge conflicts during upstream syncs, all CE-only translations live in:
`<module>/src/main/res/values-<lang>/strings_ce.xml`.

Six modules have them: `core`, `downloads`, `modes/film`, `player/local`, `settings` and `setup`.

## Steps

1. Add or edit the English string in the module's default `src/main/res/values/strings.xml`.
2. Add or update the translation in that module's `values-<lang>/strings_ce.xml`, for all 48
   languages.
3. Run the check under Verification.

## 48 Supported Languages

The 48 target languages are:
`ar`, `az`, `b+es+419`, `b+fil`, `bg`, `bn`, `ca`, `cs-rCZ`, `da`, `de`, `el`, `eo`, `es`, `es-rMX`, `et`, `fa`, `fi`, `fr`, `hi`, `hr`, `hu`, `in`, `it`, `iw`, `ja`, `ko`, `lt`, `lv`, `ms`, `nb`, `nl`, `nn`, `pl`, `pt`, `pt-rBR`, `ro`, `ru`, `sk`, `sl`, `sr`, `sv`, `th`, `tr`, `uk`, `vi`, `yue`, `zh-rCN`, `zh-rTW`.

## Rules for CE Translations

1. **Placeholders:** Every placeholder (`%s`, `%d`, `%1$s`, `%2$d`, etc.) in the English string must be present in the translated string.
2. **Escaping:** Single quotes/apostrophes (`'`) must be escaped as `\'`. Double quotes must be escaped as `\"`. Ampersands must be written as `&amp;`.
3. **Plurals:** Plural quantities must follow CLDR rules for that language (e.g., `one`/`few`/`many`/`other` for Slavic languages; `other` for Japanese/Chinese; `zero`/`one`/`two`/`few`/`many`/`other` for Arabic).
4. **String arrays:** Option label arrays in `settings/src/main/res/values/string_arrays.xml` reference `@string/<key>`. Translating the referenced `<string>` translates the array automatically. Value arrays have `translatable="false"` and are never translated.
5. **English changes:** When an English CE string changes in `res/values/strings.xml`, update the translated strings in all 48 `strings_ce.xml` files.
6. **Changing upstream text:** Never edit upstream's `values-<lang>/strings.xml`, not even to put the app name in. Add a CE key (`ce_<upstream key>`, e.g. `ce_welcome`) with its translations in `strings_ce.xml`, and point the code at it. Upstream's key stays as Weblate ships it, so syncs don't conflict.
7. **Upstream collisions:** If an upstream sync introduces a string with the same key, Android AAPT fails on duplicate resources. Simply delete the key from `strings_ce.xml` so upstream's Weblate translation takes over.

## Findroid's untranslated strings (`strings_fill.xml`)

Findroid's own strings are translated on its Weblate, and many languages are far from complete
there. Where a language has no translation of a Findroid key, Ephyra's own goes into
`<module>/src/main/res/values-<lang>/strings_fill.xml` (#1260). Upstream's `strings.xml` is still
never edited.

```bash
python3 .claude/skills/translate-strings/scripts/fill-translations.py status         # the gap per language
python3 .claude/skills/translate-strings/scripts/fill-translations.py missing <lang> # the work list, as JSON
python3 .claude/skills/translate-strings/scripts/fill-translations.py prune          # after an upstream sync
python3 .claude/skills/translate-strings/scripts/fill-translations.py check          # also run by check-translations.py
```

1. A fill is only for a key Findroid has and the language's `strings.xml` lacks. A CE key goes in
   `strings_ce.xml`, as before.
2. Weblate's translation wins. When a sync brings a translation of a filled key, the build fails on
   a duplicate resource until `prune` has removed the fill. Never keep the fill by removing the key
   from `strings.xml`.
3. Translate with the language's own `strings.xml` and `strings_ce.xml` as the glossary, and have a
   second model read every string against the English before it is committed (#1258, #1259).
4. The same rules as for CE strings apply: placeholders, escaping, plural quantities.

## Verification

To verify that all CE-only strings are present and have valid placeholders/quantities:

```bash
python3 .claude/skills/translate-strings/scripts/check-translations.py
```

The script calls a string CE-only when it isn't in `upstream/main`, so it needs that ref:

```bash
git remote add upstream https://github.com/jarnedemeulemeester/findroid.git   # once
git fetch upstream main --no-tags
```

This script exits with code 0 if all 48 languages are complete and valid, or non-zero with error details.
CI runs this check on every PR to prevent untranslated strings from entering `main`. It also runs
`fill-translations.py check`, which fails on a fill that duplicates a key of `strings.xml` or of
`strings_ce.xml`, is not a Findroid key, or has wrong placeholders or plural quantities.
