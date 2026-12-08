#!/usr/bin/env python3
# Что: текст страницы GitHub Release из абзаца .github/RELEASE.md и журнала.
# Зачем: ручная правка абзаца не затирается следующей выкладкой.
# Когда: шаг «Текст релиза» в workflow «Релиз». Сам релиз скрипт не создаёт.
# Нельзя сломать:
#   - номер берётся из аргумента или из changelog.json, буква v в начале срезается;
#   - заголовок релиза этот скрипт не пишет: его ставит workflow, «CF.lumen QS Tiles [номер]»;
#   - текст релиза начинается с абзаца .github/RELEASE.md, как он лежит. README сюда не копировать;
#   - «Что нового» дописывается после этого абзаца, не вместо него. У единственной сборки 1.00 этого блока нет;
#   - публичный текст дальше править от README.md, RELEASE.md и LICENSE, как они есть, не от старых черновиков;
#   - имя файла этот скрипт не пишет: на витрине cf-lumen-qs-tiles_номер.apk;
#   - 1.00 — первая публичная сборка. Тестовые теги сняты, блок «Что нового» к ней не клеится;
#   - это исключение только для номера 1.00, на следующие его не копировать;
#   - любая другая версия обязана получить «Что нового» из своей записи журнала.
import json
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[1]
base = (root / ".github" / "RELEASE.md").read_text(encoding="utf-8").rstrip()
data = json.loads((root / "changelog.json").read_text(encoding="utf-8"))
want = sys.argv[1] if len(sys.argv) > 1 and sys.argv[1] else data["version"]
if want.startswith("v"):
    want = want[1:]
# Первая публичная сборка. Абзац RELEASE.md и есть весь текст.
if want == "1.00":
    sys.stdout.write(base + "\n")
    raise SystemExit(0)
entry = None
for item in data.get("history") or []:
    if item.get("version") == want:
        entry = item
        break
if entry is None:
    sys.stderr.write("В журнале нет записи " + want + "\n")
    raise SystemExit(1)
title = "Что нового в " + str(entry.get("version") or want)
when = entry.get("at") or ""
if when:
    title += " (" + when + ")"
lines = [str(x).strip() for x in (entry.get("items") or []) if str(x).strip()]
extra = title
if lines:
    extra += "\n\n" + "\n".join(lines)
sys.stdout.write(base + "\n\n" + extra + "\n")
