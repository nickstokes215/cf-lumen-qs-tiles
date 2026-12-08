# CF.Lumen QS Tiles

Мини-приложение для Android. Оно добавляет две плитки в быстрые настройки (Quick Settings) к старому CF.lumen (`eu.chainfire.lumen`, Chainfire, v3.74), чтобы включать фильтр, ночь, день и автомат, не открывая само приложение.

Своего окна и иконки в лаунчере нет. Снаружи видны только плитки.

| Плитка | Класс | Короткое нажатие | Долгое нажатие |
|---|---|---|---|
| Экран, иконка солнца | `ScreenTileService` | Ночь (`red;-3`) или день (`k:2700;-3`) | Автомат (`auto;-3`) |
| CF.lumen, иконка полумесяца | `PowerTileService` | Вкл. или Откл. | Настройки CF.lumen |

Заголовок плитки не меняется. Меняется только подпись: «Ночь», «День», «Авто», «Вкл.», «Откл.». На OxygenOS смена заголовка выкидывает плитку из шторки.

## Как это работает

CF.lumen Pro показывает уведомление с кнопками Enable, Disable, Sleep, Wake, Options. Приложение жмёт ту же кнопку, что и палец: `PendingIntent.send()`. Это основной путь для вкл/выкл и для ночи/дня, пока фильтр включён.

Кнопок Sleep и Wake нет, когда фильтр выключен. Тогда уходит команда плагина Locale, та же, что использует Tasker:

- действие `com.twofortyfouram.locale.intent.action.FIRE_SETTING`
- приёмник `eu.chainfire.lumen/.receivers.RemoteControlFireReceiver`
- в extra `com.twofortyfouram.locale.intent.extra.BUNDLE` строка `eu.chainfire.lumen.EXTRA_REMOTE_CONTROL_FILTER`

Хвост `-3` значит «яркость не менять». Третье поле из настроек (`;0`) в команду не копируется.

День специально не `auto`. Ночью при включённых Sleep in the dark и расписании сна `auto` сразу возвращает красный фильтр, и кажется, что нажатие ничего не сделало.

Автомат — это мастер-режим Automatic из настроек CF.lumen, а не отдельный цвет. Если дневной фильтр стоит Disabled, днём «Авто» экран не красит. После заката берётся температура заката, в часы сна — красный.

Состояние читается из `filter_last` в

`/data/data/eu.chainfire.lumen/shared_prefs/eu.chainfire.lumen_preferences.xml`

Голова строки до первой `;`:

- `red` — ночь
- `k:` — день (температура)
- `auto` — автомат
- `disabled` — выключено

Кнопки уведомления для этого не подходят: Sleep видна и в автомате, и на ручной температуре.

## Что нужно

- Android 8 и новее (minSdk 26). Проверено на Android 15.
- Установленный CF.lumen. Кнопки в уведомлении есть в Pro.
- Root (KernelSU, Magisk или аналог) желателен. Он нужен, чтобы прочитать чужие настройки, выдать доступ к уведомлениям и послать `am broadcast`, если обычный broadcast приёмник проигнорировал. Без root вкл/выкл всё равно может работать через кнопки уведомления, если доступ выдан руками.

Пакет: `eu.chainfire.lumen.qs`.

## Установка

Собрать debug-APK (`./gradlew assembleDebug`) и поставить поверх:

```bash
su -c pm install -r /sdcard/Download/lumen-qs.apk
su -c cmd statusbar add-tile eu.chainfire.lumen.qs/.PowerTileService
su -c cmd statusbar add-tile eu.chainfire.lumen.qs/.ScreenTileService
```

В KernelSU или Magisk root выдаётся пакету `eu.chainfire.lumen.qs`.

Если плитка пропала после обновления, добавь её той же командой `add-tile`. Имя компонента с версии 1.0 (versionCode 4): `ScreenTileService` и `PowerTileService`. Старые имена `SleepWakeTileService` и `DisableEnableTileService` больше не существуют.

## Сборка

Нужны JDK 17, Android SDK 34 и Gradle 8.7. В каталоге проекта:

```bash
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

`local.properties` с `sdk.dir` в репозиторий не входит. Создай его у себя или положи SDK в стандартный путь.

Сторонних библиотек нет специально: те же исходники можно собрать в AIDE на телефоне. Новый проект Android App, пакет `eu.chainfire.lumen.qs`, minSdk 26, activity из шаблона удалить. Дальше положить манифест, java, drawable и strings из этого репозитория.

## Настройка без пересборки

Файл `/sdcard/lumen-qs.conf`, строки `ключ=значение`, решётка — комментарий. Пример лежит в `lumen-qs.conf.example`.

```
sleep=red;-3
wake=k:2700;-3
disable=disabled;-3
enable=auto;-3
automatic=auto;-3
# options=eu.chainfire.lumen/.ui.MainActivity
```

Кэш команд живёт 30 секунд.

## Файлы

Имена совпадают с работой класса. Случайных имён нет.

| Файл | Зачем |
|---|---|
| `ScreenTileService.java` | Плитка «Экран» |
| `PowerTileService.java` | Плитка «CF.lumen» |
| `TileLongPressActivity.java` | Долгое нажатие. У «Экрана» включает автомат, у «CF.lumen» открывает настройки. Окна нет |
| `LumenBridge.java` | Команды, чтение состояния, root-broadcast |
| `LumenNotificationListener.java` | Нажатие кнопок уведомления CF.lumen |
| `RootShell.java` | Запуск `su` (KernelSU, Magisk) |
| `ic_tile_screen.xml` | Белое солнце над горизонтом |
| `ic_tile_power.xml` | Белый полумесяц |
| `discover-cf-lumen.sh` | Ручная разведка компонентов CF.lumen, только чтение |
| `lumen-qs.conf.example` | Пример переопределения команд |

Журнал: `logcat -s LumenQS`.
