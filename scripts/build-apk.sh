#!/bin/sh
# Что: собрать подписанный APK Android — единственную оболочку этого проекта.
# Зачем: получить тот же пакет, который потом кладётся на страницу релиза.
# Когда: вручную на машине, где уже есть универсальный ключ. По тегу APK собирает workflow «Релиз».
# Нельзя сломать:
#   - versionName приходит из changelog.json, versionCode этот скрипт не увеличивает и не откатывает;
#   - служебный versionCode не равен номеру для людей и не выводится из него;
#   - на витрине файл называется cf-lumen-qs-tiles_НОМЕР.apk, переименование делает workflow;
#   - здесь остаётся запас без номера: dist/cf-lumen-qs-tiles.apk;
#   - подпись только универсальным ключом разработчика (CN=Android Debug), не личным ключом другого проекта;
#   - пароль и keystore в репозиторий не писать: их передаёт окружение;
#   - нет ключа — новую подпись не выдумывать и отладочный keystore машины не создавать;
#   - отпечаток в signing.sha256 не подменять, чтобы сборка «просто прошла».
set -eu
ROOT="$(CDPATH= cd -- "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
export ANDROID_HOME="${ANDROID_HOME:-/opt/android-sdk}"
export ANDROID_SDK_ROOT="$ANDROID_HOME"
export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-17-openjdk-amd64}"

mkdir -p dist
SPARE="dist/cf-lumen-qs-tiles.apk"

# Нет секрета — в релиз и в запас уходит уже лежащий пакет. Gradle не запускается.
if [ -z "${LUMEN_QS_STORE_PASS:-}" ] || [ -z "${LUMEN_QS_KEYSTORE:-}" ]; then
  if [ -f "$SPARE" ]; then
    echo "Нет секрета универсального ключа. Остаётся $SPARE, новая подпись не создаётся."
    exit 0
  fi
  echo "Нет LUMEN_QS_KEYSTORE и LUMEN_QS_STORE_PASS, и нет $SPARE." >&2
  exit 1
fi
if [ ! -f "$LUMEN_QS_KEYSTORE" ]; then
  echo "Нет файла ключа: $LUMEN_QS_KEYSTORE" >&2
  exit 1
fi

ALIAS="${LUMEN_QS_KEY_ALIAS:-androiddebugkey}"
KEY_PASS="${LUMEN_QS_KEY_PASS:-$LUMEN_QS_STORE_PASS}"
# Временный файл для Gradle. В git он не входит. При обрыве сборки пароль не остаётся лежать.
trap 'rm -f keystore.properties' EXIT
cat > keystore.properties <<EOF
storeFile=$LUMEN_QS_KEYSTORE
storePassword=$LUMEN_QS_STORE_PASS
keyAlias=$ALIAS
keyPassword=$KEY_PASS
EOF

"$ROOT/gradlew" assembleRelease --no-daemon
APK="app/build/outputs/apk/release/app-release.apk"
test -f "$APK"
cp "$APK" "$SPARE"

# Чужой сертификат на витрину не кладём: телефон не примет его поверх уже стоящего пакета.
python3 - "$SPARE" signing.sha256 <<'PY'
import subprocess, sys
apk, expected_path = sys.argv[1], sys.argv[2]
expected = open(expected_path, encoding="utf-8").read().strip().lower()
out = subprocess.check_output(["keytool", "-printcert", "-jarfile", apk], text=True)
digest = ""
for line in out.splitlines():
    if "SHA256:" in line:
        digest = line.split("SHA256:", 1)[1].strip().replace(":", "").lower()
        break
if digest != expected:
    sys.stderr.write("Отпечаток %s не совпал с signing.sha256\n" % digest)
    raise SystemExit(1)
print("отпечаток совпал")
PY
ls -lh "$SPARE"
