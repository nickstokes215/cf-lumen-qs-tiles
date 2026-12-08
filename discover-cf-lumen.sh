#!/system/bin/sh
# Что: чтение состава CF.lumen в текстовый файл на телефоне.
# Зачем: сверить имена компонентов, не включая фильтр.
# Когда: вручную из Termux, от root. Сборку пакета этот файл не делает.
# Нельзя сломать: скрипт только читает. Broadcast он не шлёт и настройки CF.lumen не пишет.
# Файл оставлен в дереве специально, как запись первой разведки. В установленный пакет он не входит.

PKG=eu.chainfire.lumen
OUT=/sdcard/Download/cf-lumen-discovery.txt

if [ "$(id -u)" != "0" ]; then
    echo "Нет uid 0. Запусти: su -c sh $0"
    exit 1
fi

{
    echo "===== 1. пакет ====="
    pm path "$PKG"
    echo
    echo "===== 2. activity / receiver / service и их action ====="
    dumpsys package "$PKG" | grep -E "Activity |Receiver |Service |Action:|Category:|exported=|$PKG/"
    echo
    echo "===== 3. строки из apk (имена intent и extra) ====="
    APK=$(pm path "$PKG" | head -n 1 | cut -d: -f2)
    echo "apk=$APK"
    if [ -n "$APK" ]; then
        if command -v strings >/dev/null 2>&1; then
            STR=strings
        else
            STR="toybox strings"
        fi
        $STR "$APK" | grep -E "chainfire\.lumen|twofortyfouram|EXTRA_|REMOTE|FILTER|Option|Sleep|Disable" | sort -u
    fi
    echo
    echo "===== 4. кнопки уведомления ====="
    dumpsys notification --noredact | grep -n -E "$PKG|Sleep|Wake|Disable|Enable|Sundown|PendingIntent|act=|cmp=" | head -n 200
    echo
    echo "===== 5. ключи настроек (координаты вырезаны) ====="
    PREF=/data/data/$PKG/shared_prefs/${PKG}_preferences.xml
    echo "file=$PREF"
    if [ -f "$PREF" ]; then
        grep -v -E "latitude|longitude|location_" "$PREF"
    else
        ls -l /data/data/$PKG/shared_prefs/
    fi
    echo
    echo "===== 6. как ловить нажатие в самом CF.lumen ====="
    echo "В другом окне: logcat -c && logcat -v brief | grep -i lumen"
    echo "Потом в CF.lumen нажми Sleep, Wake, Disable, Enable, Options."
    echo "В логе ищи cmp= eu.chainfire.lumen и act="
} > "$OUT" 2>&1

echo "Готово: $OUT"
echo "Дальше пробный фильтр (экран станет красным, если приёмник жив):"
echo "am broadcast --include-stopped-packages -a com.twofortyfouram.locale.intent.action.FIRE_SETTING -p $PKG --es eu.chainfire.lumen.EXTRA_REMOTE_CONTROL_FILTER 'red;-3'"
