#!/usr/bin/env python3
# Что: сверка SHA-256 сертификата APK с файлом signing.sha256.
# Зачем: на витрину не должен попасть чужой ключ. Иначе пакет не встанет поверх уже стоящего.
# Когда: scripts/build-apk.sh и workflow «Релиз», и для новой сборки, и для запасного файла.
# Нельзя сломать: keytool эту подпись не видит, у пакета схема v2, не JAR.
# Ищется apksigner из ANDROID_HOME. Отпечаток в signing.sha256 не подменять, чтобы проверка прошла.
import glob
import os
import subprocess
import sys

if len(sys.argv) != 3:
    sys.stderr.write("нужны путь к apk и путь к signing.sha256\n")
    raise SystemExit(2)

apk, expected_path = sys.argv[1], sys.argv[2]
expected = open(expected_path, encoding="utf-8").read().strip().lower()
home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or "/opt/android-sdk"
tools = sorted(glob.glob(os.path.join(home, "build-tools", "*", "apksigner")))
if not tools:
    sys.stderr.write("нет apksigner в " + home + "\n")
    raise SystemExit(1)

out = subprocess.check_output([tools[-1], "verify", "--print-certs", apk], text=True)
digest = ""
for line in out.splitlines():
    marker = "SHA-256 digest:"
    if marker in line:
        digest = line.split(marker, 1)[1].strip().lower()
        break
if digest != expected:
    sys.stderr.write("отпечаток %s не совпал с %s\n" % (digest or "пусто", expected))
    raise SystemExit(1)
print("отпечаток совпал")
