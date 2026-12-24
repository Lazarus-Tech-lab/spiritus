#!/usr/bin/env python3
"""Генератор словаря эмодзи для Android (#458): CLDR ru+en + Unicode Emoji → компактный asset.

Использование:
    python3 scripts/gen_emoji_dict.py <каталог-с-исходниками> [выход]

Каталог исходников (только stdlib, сеть скрипту не нужна):
    ann-ru.json, ann-en.json  — cldr-json annotations-full
        https://raw.githubusercontent.com/unicode-org/cldr-json/main/cldr-json/cldr-annotations-full/annotations/{ru,en}/annotations.json
    der-ru.json, der-en.json  — cldr-json annotationsDerived-full (последовательности, оттенки кожи)
        https://raw.githubusercontent.com/unicode-org/cldr-json/main/cldr-json/cldr-annotations-derived-full/annotationsDerived/{ru,en}/annotations.json
    emoji-test.txt            — https://unicode.org/Public/emoji/latest/emoji-test.txt
Выход по умолчанию: spiritus-android/app/src/main/assets/emoji_dict.tsv

Формат asset (UTF-8, строка = один эмодзи без оттенка кожи, поля через TAB, строки с '#' — комментарии):
    эмодзи ⇥ группа(0..) ⇥ short_name(en, snake_case) ⇥ имя_ru ⇥ ключевые слова ru+en через '|' ⇥ вариант с оттенком 🏻 (или пусто)
Порядок строк = порядок Unicode (emoji-test.txt). Оттенок 🏻 в шестом поле заменяется
на выбранный (🏼🏽🏾🏿) на устройстве. Эмодзи — в полностью квалифицированной форме (с U+FE0F где нужно).
"""
import json
import os
import re
import sys

TONES = "\U0001F3FB\U0001F3FC\U0001F3FD\U0001F3FE\U0001F3FF"
LIGHT = TONES[0]


def load(path, key):
    with open(path, encoding="utf-8") as f:
        return json.load(f)[key]["annotations"]


def main():
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    src = sys.argv[1]
    out = sys.argv[2] if len(sys.argv) > 2 else os.path.join(
        os.path.dirname(os.path.abspath(__file__)), "..", "spiritus-android", "app", "src", "main", "assets", "emoji_dict.tsv")
    ann = {}
    for lang in ("ru", "en"):
        merged = {}
        merged.update(load(os.path.join(src, f"der-{lang}.json"), "annotationsDerived"))
        merged.update(load(os.path.join(src, f"ann-{lang}.json"), "annotations"))
        ann[lang] = merged

    def lookup(lang, e):
        m = ann[lang]
        return m.get(e) or m.get(e.replace("️", "")) or m.get(e + "️")

    version = ""
    groups, entries = [], []  # entries: (emoji, group, name_en_fallback)
    pat = re.compile(r"^([0-9A-F ]+?)\s*;\s*fully-qualified\s*#\s*(\S+)\s+E[\d.]+\s+(.*)$")
    with open(os.path.join(src, "emoji-test.txt"), encoding="utf-8") as f:
        for line in f:
            line = line.rstrip("\n")
            if line.startswith("# Version:"):
                version = line.split(":", 1)[1].strip()
            elif line.startswith("# group:"):
                groups.append(line.split(":", 1)[1].strip())
            elif not line.startswith("#"):
                m = pat.match(line)
                if m:
                    entries.append((m.group(2), len(groups) - 1, m.group(3)))
    all_set = {e for e, _, _ in entries}

    rows = []
    for e, g, fallback in entries:
        if any(t in e for t in TONES):
            continue
        if g < 0 or groups[g] == "Component":
            continue
        # вариант с оттенком: по CLDR/Unicode тот же эмодзи с 🏻 после модифицируемых символов
        tone = ""
        for cand in tone_candidates(e):
            if cand in all_set:
                tone = cand
                break
        en, ru = lookup("en", e), lookup("ru", e)
        name_en = (en["tts"][0] if en and en.get("tts") else fallback)
        name_ru = (ru["tts"][0] if ru and ru.get("tts") else name_en)
        short = re.sub(r"[^a-z0-9]+", "_", name_en.lower()).strip("_")
        kws = []
        for a in (ru, en):
            for k in (a or {}).get("default", []):
                k = k.strip().replace("|", " ")
                if k and k not in kws:
                    kws.append(k)
        rows.append((e, g, short, name_ru, "|".join(kws), tone))

    os.makedirs(os.path.dirname(os.path.abspath(out)), exist_ok=True)
    with open(out, "w", encoding="utf-8", newline="\n") as f:
        f.write(f"# Spiritus emoji dict (#458). Unicode Emoji {version}, CLDR ru+en. Сгенерировано scripts/gen_emoji_dict.py — не править руками.\n")
        f.write("# groups: " + "|".join(g for g in groups if g != "Component") + "\n")
        for r in rows:
            f.write("\t".join(str(x) for x in r) + "\n")
    print(f"{len(rows)} эмодзи, {os.path.getsize(out)} байт → {out}")


def tone_candidates(e):
    """Строки-кандидаты «эмодзи с оттенком 🏻»: модификатор после первого символа и после каждого ZWJ-элемента."""
    cps = list(e)
    cands = []
    # вставка после первого базового символа (с учётом FE0F — он заменяется модификатором)
    def build(positions):
        out, i = [], 0
        for i, c in enumerate(cps):
            if c == "️" and i - 1 in positions:
                continue
            out.append(c)
            if i in positions:
                out.append(LIGHT)
        return "".join(out)
    # все не-ZWJ базовые символы, кроме FE0F/ZWJ и пола/профессий-символов — перебираем варианты
    idx = [i for i, c in enumerate(cps) if c not in ("️", "‍")]
    cands.append(build({idx[0]}))                 # один человек / жест
    if len(idx) > 1:
        cands.append(build({i for i in idx if i != idx[-1] and True}))
        cands.append(build({idx[0], idx[-1]}))
        cands.append(build(set(idx)))
        cands.append(build({idx[0], idx[1]}))
    return cands


if __name__ == "__main__":
    main()
