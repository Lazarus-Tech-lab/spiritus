#!/usr/bin/env python3
"""Семантическое трёхстороннее слияние spiritus.llmflow / sync.manifest.json (#474).

Git merge-драйвер (подключается `bash scripts/harness/setup-merge-drivers.sh`):
    python3 scripts/harness/llmflow_merge.py %O %A %B      # база, наша (результат пишется сюда), их

Ручной запуск при уже случившемся конфликте (берёт стадии из индекса git):
    python3 scripts/harness/llmflow_merge.py --resolve spiritus.llmflow sync.manifest.json

Правила (параллельные задачи почти всегда дописывают, а не переписывают):
  - одинаково с обеих сторон / изменила одна сторона — берём изменение;
  - словари — по ключам рекурсивно; списки объектов с "id" — по id (порядок: база → новые master → новые ветки);
  - поля *version* — всегда сумма приращений обеих сторон, даже при совпадении (template_version, expected_version,
    spec_version); прочие числа (координаты и т.п.), изменённые обеими по-разному, — конфликт;
  - текстовые поля (notes/desc/description/text), которые обе стороны ДОПИСАЛИ к непустой базе, — база + их + наша;
  - всё прочее, изменённое обеими по-разному, — настоящий конфликт: выход 1, git оставит маркеры.
"""
import json
import subprocess
import sys


class Conflict(Exception):
    pass


TEXT_KEYS = {"notes", "desc", "description", "text"}  # свободный текст: дописки обеих сторон склеиваем


def _key(path):
    return path.rsplit(".", 1)[-1] if "." in path else path


def merge(b, o, t, path="$"):
    # Версии: каждая сторона подняла — складываем приращения, даже если числа совпали (184→185 и 184→185 = 186),
    # иначе локальная LLM, синхронизированная на 185 после одной правки, не увидит вторую.
    if "version" in _key(path) and all(isinstance(x, int) and not isinstance(x, bool) for x in (b, o, t)):
        return b + (o - b) + (t - b)
    if o == t and not (isinstance(o, (dict, list)) and o != b):
        return o  # одинаковые контейнеры, изменённые обеими сторонами, разбираем глубже (там могут быть версии)
    if o == b:
        return t
    if t == b:
        return o
    if isinstance(o, dict) and isinstance(t, dict):
        b = b if isinstance(b, dict) else {}
        out = {}
        for k in list(o.keys()) + [k for k in t.keys() if k not in o]:
            ok, tk, bk = k in o, k in t, k in b
            if ok and tk:
                out[k] = merge(b.get(k), o[k], t[k], f"{path}.{k}")
            elif ok:  # у них ключа нет: удалён ими (если не меняли у себя) или добавлен нами
                if bk and o[k] == b[k]:
                    continue
                if bk:
                    raise Conflict(f"{path}.{k}: удалён с одной стороны, изменён с другой")
                out[k] = o[k]
            else:
                if bk and t[k] == b[k]:
                    continue
                if bk:
                    raise Conflict(f"{path}.{k}: удалён с одной стороны, изменён с другой")
                out[k] = t[k]
        return out
    if isinstance(o, list) and isinstance(t, list) and all(isinstance(x, dict) and "id" in x for x in o + t):
        b = b if isinstance(b, list) else []

        def keyed(lst):  # повторяющиеся id (бывают в changelog) различаем номером вхождения — ничего не теряем
            seen, out = {}, {}
            for x in lst:
                if isinstance(x, dict) and "id" in x:
                    n = seen.get(x["id"], 0); seen[x["id"]] = n + 1
                    out[(x["id"], n)] = x
            return out
        bm, om, tm = keyed(b), keyed(o), keyed(t)
        order = list(bm) + [k for k in tm if k not in bm] + [k for k in om if k not in bm and k not in tm]
        out = []
        for i in order:
            if i in om and i in tm:
                out.append(merge(bm.get(i), om[i], tm[i], f"{path}[{i}]"))
            elif i in om:
                if i in bm and om[i] == bm[i]:
                    continue  # удалён ими
                if i in bm:
                    raise Conflict(f"{path}[{i[0]}]: удалён с одной стороны, изменён с другой")
                out.append(om[i])
            elif i in tm:
                if i in bm and tm[i] == bm[i]:
                    continue  # удалён нами
                if i in bm:
                    raise Conflict(f"{path}[{i[0]}]: удалён с одной стороны, изменён с другой")
                out.append(tm[i])
        return out
    if isinstance(o, list) and isinstance(t, list) and all(not isinstance(x, (dict, list)) for x in o + t):
        b = b if isinstance(b, list) else []
        return [x for x in o if x in t or x not in b] + [x for x in t if x not in o and x not in b]
    if (_key(path) in TEXT_KEYS and all(isinstance(x, str) for x in (b, o, t)) and b
            and o.startswith(b) and t.startswith(b)):
        return b + t[len(b):] + o[len(b):]
    raise Conflict(f"{path}: обе стороны изменили по-разному")


def load(path):
    with open(path, encoding="utf-8") as f:
        return json.load(f)


def dump(path, data):
    with open(path, "w", encoding="utf-8") as f:
        f.write(json.dumps(data, ensure_ascii=False, indent=2) + "\n")


def stage(n, path):
    r = subprocess.run(["git", "show", f":{n}:{path}"], capture_output=True, text=True, check=True)
    return json.loads(r.stdout)


def main(argv):
    if len(argv) >= 2 and argv[0] == "--resolve":
        rc = 0
        for p in argv[1:]:
            try:
                dump(p, merge(stage(1, p), stage(2, p), stage(3, p)))
                subprocess.run(["git", "add", p], check=True)
                print(f"✔ {p}: слито семантически")
            except Conflict as e:
                print(f"✘ {p}: {e}", file=sys.stderr); rc = 1
            except (subprocess.CalledProcessError, json.JSONDecodeError, TypeError) as e:
                print(f"✘ {p}: нет стадий конфликта или битый JSON ({e})", file=sys.stderr); rc = 1
        return rc
    if len(argv) != 3:
        print(__doc__, file=sys.stderr)
        return 2
    base_p, ours_p, theirs_p = argv
    try:
        dump(ours_p, merge(load(base_p), load(ours_p), load(theirs_p)))
        return 0
    except (Conflict, json.JSONDecodeError, TypeError) as e:
        print(f"llmflow_merge: {e}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
