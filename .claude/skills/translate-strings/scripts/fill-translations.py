#!/usr/bin/env python3
"""
fill-translations.py

Findroid's shared strings are translated on its Weblate, into
<module>/src/main/res/values-<lang>/strings.xml. Those files are not edited here. Where a
language has no translation of a Findroid key yet, Ephyra's own goes into
<module>/src/main/res/values-<lang>/strings_fill.xml (#1260). As soon as Weblate translates the
key, the fill has to go: two resources with one name fail the build.

A "Findroid key" is a translatable <string> or <plurals> in the default res/values/strings.xml
of a module that also exists in upstream/main for that module.

Commands:
  status            how many Findroid keys each language still shows in English
  missing <lang>    the keys of <lang> that have no translation, as JSON (module, name, kind,
                    English text or plural items): the work list for a translator
  prune             remove from every strings_fill.xml the keys that strings.xml now has, and
                    delete a file that ends up empty. Run after every upstream sync.
  check             fail when a fill is a duplicate, is not a Findroid key, or has wrong
                    placeholders, plural quantities or an unescaped apostrophe. With
                    --complete it also fails when a Findroid key has no translation at all.

`check` is also run by check-translations.py, so CI covers it.
"""

import importlib.util
import json
import os
import re
import sys

_HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location(
    "check_translations", os.path.join(_HERE, "check-translations.py")
)
ct = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(ct)

FILL = "strings_fill.xml"


def read(path):
    if not os.path.exists(path):
        return None
    with open(path, "r", encoding="utf-8", newline="") as f:
        return f.read()


def lang_path(mod, lang, fname):
    return os.path.join(ct.REPO_ROOT, f"{mod}/src/main/res/values-{lang}/{fname}")


def findroid_keys():
    """{(module, name): ('string', text) | ('plurals', items)} for every Findroid key."""
    keys = {}
    for mod in ct.MODULES:
        rel = f"{mod}/src/main/res/values/strings.xml"
        head = read(os.path.join(ct.REPO_ROOT, rel))
        upstream = ct.get_git_file("upstream/main", rel)
        if not head or not upstream:
            continue
        ours = ct.parse_xml_elements(head)
        theirs = ct.parse_xml_elements(upstream)
        for name, data in ours["string"].items():
            if name in theirs["string"]:
                keys[(mod, name)] = ("string", data["text"])
        for name, data in ours["plurals"].items():
            if name in theirs["plurals"]:
                keys[(mod, name)] = ("plurals", data["items"])
    return keys


def names_in(text):
    parsed = ct.parse_xml_elements(text)
    return set(parsed["string"]) | set(parsed["plurals"])


def untranslated(lang, keys):
    """The Findroid keys of [lang] that neither strings.xml nor strings_fill.xml has."""
    missing = []
    for mod in ct.MODULES:
        have = names_in(read(lang_path(mod, lang, "strings.xml")))
        have |= names_in(read(lang_path(mod, lang, FILL)))
        missing += [(m, n) for (m, n) in keys if m == mod and n not in have]
    return missing


def status():
    keys = findroid_keys()
    print(f"Findroid keys: {len(keys)}. Per language: in English / filled by Ephyra.")
    rows = []
    for lang in ct.LANGUAGES:
        filled = sum(
            len(names_in(read(lang_path(mod, lang, FILL)))) for mod in ct.MODULES
        )
        rows.append((len(untranslated(lang, keys)), filled, lang))
    for english, filled, lang in sorted(rows, key=lambda r: (-r[0], r[2])):
        print(f"  {lang:10} {english:4} / {filled}")
    return 0


def missing(lang):
    keys = findroid_keys()
    out = []
    for mod, name in untranslated(lang, keys):
        kind, value = keys[(mod, name)]
        out.append({"module": mod, "name": name, "kind": kind, "english": value})
    json.dump(out, sys.stdout, ensure_ascii=False, indent=1)
    print()
    return 0


def remove_element(text, name):
    """[text] without the <string> or <plurals> named [name], its line included."""
    pattern = re.compile(
        r'^[ \t]*<(string|plurals)\s+name="' + re.escape(name) + r'"[^>]*>.*?</\1>[ \t]*\r?\n',
        re.DOTALL | re.MULTILINE,
    )
    return pattern.subn("", text, count=1)


def prune():
    removed = 0
    for lang in ct.LANGUAGES:
        for mod in ct.MODULES:
            path = lang_path(mod, lang, FILL)
            text = read(path)
            if text is None:
                continue
            weblate = names_in(read(lang_path(mod, lang, "strings.xml")))
            for name in sorted(names_in(text) & weblate):
                text, n = remove_element(text, name)
                if n:
                    removed += 1
                    print(f"  [{lang}] {mod}:{name} is translated upstream now, fill removed")
                else:
                    print(f"  [{lang}] {mod}:{name}: could not remove it, do it by hand")
            if not names_in(text):
                os.remove(path)
                print(f"  [{lang}] {mod}: {FILL} is empty, file removed")
            else:
                with open(path, "w", encoding="utf-8", newline="") as f:
                    f.write(text)
    print(f"Removed {removed} fill(s).")
    return 0


def check(complete=False):
    keys = findroid_keys()
    errors = []
    filled = 0
    for lang in ct.LANGUAGES:
        for mod in ct.MODULES:
            text = read(lang_path(mod, lang, FILL))
            if text is None:
                continue
            parsed = ct.parse_xml_elements(text)
            if not parsed["string"] and not parsed["plurals"]:
                errors.append(f"[{lang}] {mod}/{FILL} has no entries or does not parse")
                continue
            weblate = names_in(read(lang_path(mod, lang, "strings.xml")))
            ce = names_in(read(lang_path(mod, lang, "strings_ce.xml")))
            for kind in ("string", "plurals"):
                for name, data in parsed[kind].items():
                    filled += 1
                    where = f"[{lang}] {mod}:{name}"
                    if name in weblate:
                        errors.append(f"{where} is in strings.xml too: run fill-translations.py prune")
                    if name in ce:
                        errors.append(f"{where} is in strings_ce.xml too")
                    if (mod, name) not in keys:
                        errors.append(f"{where} is not a Findroid key: it belongs in strings_ce.xml")
                        continue
                    en_kind, en = keys[(mod, name)]
                    if en_kind != kind:
                        errors.append(f"{where} is a <{kind}> but the English is a <{en_kind}>")
                        continue
                    if kind == "string":
                        en_ph = sorted(ct.extract_placeholders(en))
                        tr_ph = sorted(ct.extract_placeholders(data["text"]))
                        if en_ph != tr_ph:
                            errors.append(f"{where} placeholder mismatch - EN: {en_ph} vs TR: {tr_ph}")
                        if ct.has_unescaped_apostrophe(ct.full_text(data["elem"])):
                            errors.append(f"{where} has an unescaped apostrophe (write \\')")
                    else:
                        for q in ct.PLURAL_REQUIRED_QUANTITIES.get(lang, ["other"]):
                            if q not in data["items"]:
                                errors.append(f"{where} misses plural quantity '{q}'")
                        for item in data["elem"]:
                            if ct.has_unescaped_apostrophe(ct.full_text(item)):
                                errors.append(f"{where} has an unescaped apostrophe (write \\')")
        if complete:
            for mod, name in untranslated(lang, keys):
                errors.append(f"[{lang}] {mod}:{name} has no translation")
    if errors:
        print(f"\nFAILED: {len(errors)} problem(s) with {FILL}.")
        for e in errors[:50]:
            print(f"  {e}")
        if len(errors) > 50:
            print(f"  ... and {len(errors) - 50} more.")
        return 1
    print(f"SUCCESS: {filled} fill(s) of Findroid keys are valid.")
    return 0


def main(argv):
    cmd = argv[1] if len(argv) > 1 else ""
    if cmd == "status":
        return status()
    if cmd == "missing" and len(argv) == 3 and argv[2] in ct.LANGUAGES:
        return missing(argv[2])
    if cmd == "prune":
        return prune()
    if cmd == "check":
        return check(complete="--complete" in argv[2:])
    print(__doc__)
    return 2


if __name__ == "__main__":
    sys.exit(main(sys.argv))
