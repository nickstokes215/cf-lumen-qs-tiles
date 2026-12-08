package eu.chainfire.lumen.qs;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.quicksettings.TileService;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Вся связь с CF.lumen (eu.chainfire.lumen, старое приложение Chainfire, v3.74).
 * Плитки сами фильтр не считают: они зовут toggleSleep / togglePower / setAutomatic
 * и рисуют то, что вернул readState().
 *
 * Зачем это вообще есть. CF.lumen умеет ночь, температуру и автомат, но живёт
 * в своём окне. Это мини-приложение добавляет две плитки в быстрые настройки
 * (Quick Settings), чтобы переключать его, не открывая.
 *
 * Как уходит команда, от точного способа к запасному:
 *  1. Кнопка уведомления CF.lumen. Это тот же PendingIntent, что жмёт палец.
 *     «Откл.» жмёт Disable: фильтр гаснет на 60 минут и сам включается обратно.
 *     Это не мастер-режим. «Вкл.» жмёт Enable и снимает паузу раньше таймера.
 *     «Ночь» / «День» жмут Sleep / Wake, пока фильтр включён.
 *  2. Явный broadcast протокола Locale на RemoteControlFireReceiver.
 *     Внутри extra BUNDLE лежит строка фильтра. Так шлёт плагин Tasker.
 *     Для короткого «Откл.» этот путь запрещён: строка disabled;-3 включает
 *     мастер-режим Disabled насовсем. Её шлёт только долгое нажатие плитки «CF.lumen».
 *  3. Тот же приёмник через root: am broadcast. sendBroadcast не кидает ошибку,
 *     даже если приёмник промолчал, поэтому root-команда уходит всегда и она
 *     абсолютная: повтор той же строки безопасен. Для паузы тоже не используется.
 *
 * Строки по умолчанию, с публичного дампа задачи Tasker на XDA:
 *   red;-3        ночь, фильтр Red. Короткое нажатие «Экрана».
 *   k:2700;-3     день, температура 2700 K. Не auto: ночью auto снова включает сон,
 *                 потому что в настройках включены Sleep in the dark и расписание.
 *   auto;-3       мастер-режим Automatic. Долгое нажатие «Экрана».
 *                 Днём, если дневной фильтр Disabled, экран не красится до заката.
 *   disabled;-3   мастер-режим Disabled насовсем. Долгое нажатие плитки «CF.lumen».
 *                 Короткое нажатие эту строку не шлёт: оно жмёт кнопку Disable
 *                 в уведомлении, пауза 60 минут.
 * Хвост -3 значит «яркость не трогать». Третье поле из prefs (;0) в команду не пишем.
 * Файл /sdcard/lumen-qs.conf переопределяет строки без пересборки.
 *
 * Состояние читаем из filter_last в shared_prefs CF.lumen (нужен root).
 * Голова до первой «;»: red — ночь, k: — день, auto — автомат, disabled — выкл.
 * Кнопки уведомления для этого не годятся: Sleep видна и в автомате, и на температуре.
 *
 * Заголовок плитки нельзя менять в рантайме. OxygenOS запоминает плитку по метке
 * и выкидывает её из шторки, если метка стала другой.
 */
public final class LumenBridge {

    public static final String TAG = "LumenQS";
    public static final String LUMEN_PKG = "eu.chainfire.lumen";

    /** Extra плагина. Ключ подтверждён дампом Tasker. */
    public static final String EXTRA_FILTER = "eu.chainfire.lumen.EXTRA_REMOTE_CONTROL_FILTER";

    /** Стандартное действие Locale/Tasker «выполнить настройку плагина». */
    public static final String ACTION_FIRE = "com.twofortyfouram.locale.intent.action.FIRE_SETTING";

    /** Куда Locale кладёт Bundle настроек плагина. Приёмник читает именно его, не корень Intent. */
    public static final String EXTRA_BUNDLE = "com.twofortyfouram.locale.intent.extra.BUNDLE";

    /** Подпись фильтра в протоколе Locale. Лежит и в bundle, и в корне. */
    public static final String EXTRA_BLURB = "com.twofortyfouram.locale.intent.extra.BLURB";

    private static final String PREFS = "lumen_qs_state";
    private static final String KEY_SLEEP = "sleeping";
    private static final String KEY_ENABLED = "enabled";
    private static final String KEY_AUTO = "automatic";
    private static final String KEY_KNOWN = "known";
    private static final String KEY_AT = "at";
    /** Момент, когда пауза CF.lumen должна кончиться. 0 — отсчёта нет. */
    private static final String KEY_PAUSE_UNTIL = "pause_until";
    /** Фильтр выключен строкой disabled;-3, а не паузой на 60 минут. */
    private static final String KEY_MASTER = "master_off";
    /**
     * В шторке Enable, а нашего отсчёта нет: фильтр погашен кнопкой, но сколько
     * минут осталось, CF.lumen нам не сообщает. Это не мастер-режим.
     */
    private static final String KEY_TEMP = "temp_pause";
    /** Столько минут гасит кнопка Disable в CF.lumen. Свой таймер фильтр не включает. */
    private static final long PAUSE_MS = 60L * 60L * 1000L;

    private static final String CONF_PATH = "/sdcard/lumen-qs.conf";

    private static final Object PROBE_LOCK = new Object();
    private static volatile boolean listenerEnsured = false;
    /** Команды из conf. Повторный su cat на каждый tap не нужен. */
    private static volatile Spec specCache;
    private static volatile long specCacheAt;

    private static final ComponentName FIRE_RECEIVER = new ComponentName(
            LUMEN_PKG, "eu.chainfire.lumen.receivers.RemoteControlFireReceiver");

    /** Дамп устройства: eu.chainfire.lumen/.ui.MainActivity, не .MainActivity в корне пакета. */
    private static final ComponentName MAIN_ACTIVITY = new ComponentName(
            LUMEN_PKG, "eu.chainfire.lumen.ui.MainActivity");

    private LumenBridge() {
    }

    public static final class State {
        /** CF.lumen установлен. */
        public final boolean installed;
        /** Сейчас режим сна (кнопка Wake видна или кэш говорит «сон»). */
        public final boolean sleeping;
        /** Фильтр включён (не Disabled). */
        public final boolean enabled;
        /** Мастер-режим Automatic, а не ручные Красный или Температура. */
        public final boolean automatic;
        /** Хотя бы один источник состояния ответил, а не только память плитки. */
        public final boolean known;
        /** Короткая строка для подписи, можно пустую. */
        public final String detail;

        /** Сколько минут паузы ещё видно на плитке. 0 — отсчёта нет. */
        public final int pauseMinutes;

        State(boolean installed, boolean sleeping, boolean enabled, boolean automatic,
                boolean known, String detail, int pauseMinutes) {
            this.installed = installed;
            this.sleeping = sleeping;
            this.enabled = enabled;
            this.automatic = automatic;
            this.known = known;
            this.detail = detail == null ? "" : detail;
            this.pauseMinutes = pauseMinutes;
        }
    }

    public static final class Spec {
        public final String sleep;
        public final String wake;
        public final String disable;
        public final String enable;
        /** Команда мастер-режима Automatic. Пусто — auto;-3. */
        public final String automatic;
        /** ComponentName.flatten, например eu.chainfire.lumen/.ui.MainActivity. Пусто — искать самим. */
        public final String options;

        Spec(String sleep, String wake, String disable, String enable, String automatic, String options) {
            this.sleep = sleep;
            this.wake = wake;
            this.disable = disable;
            this.enable = enable;
            this.automatic = automatic == null || automatic.length() == 0 ? "auto;-3" : automatic;
            this.options = options == null ? "" : options;
        }
    }

    public static void toggleSleep(Context ctx) {
        // Без su и без ожидания слушателя. Шторка не должна стоять, пока ищется root.
        if (clickKind(isSleepTest())) {
            remember(ctx, true, true, false);
            return;
        }
        if (clickKind(isWakeTest())) {
            remember(ctx, false, true, false);
            return;
        }
        State cached = readCached(ctx);
        Spec spec = loadSpec();
        String filter = cached.sleeping ? spec.wake : spec.sleep;
        if (sendFilter(ctx, filter)) {
            remember(ctx, !cached.sleeping, true, false);
        }
    }

    private static LumenNotificationListener.TitleTest isSleepTest() {
        return new LumenNotificationListener.TitleTest() {
            @Override
            public boolean matches(String title) {
                return isSleepTitle(title);
            }
        };
    }

    private static LumenNotificationListener.TitleTest isWakeTest() {
        return new LumenNotificationListener.TitleTest() {
            @Override
            public boolean matches(String title) {
                return isWakeTitle(title);
            }
        };
    }

    private static boolean clickKind(LumenNotificationListener.TitleTest test) {
        return LumenNotificationListener.click(test);
    }

    /** Долгое нажатие плитки «Экран»: мастер-режим Automatic, не красный и не температура. */
    public static void setAutomatic(Context ctx) {
        Spec spec = loadSpec();
        Log.i(TAG, "авто → " + spec.automatic);
        if (sendFilter(ctx, spec.automatic)) {
            remember(ctx, false, true, true);
            rememberPause(ctx, 0L, false);
            PauseClock.cancel(ctx);
        }
        refreshTiles(ctx);
    }

    public static void togglePower(Context ctx) {
        // Полное выключение кнопка уведомления не снимает. Сначала вернуть фильтр,
        // иначе короткое нажатие на 60 минут некуда жать: кнопки Disable уже нет.
        if (isMasterOff(readCached(ctx))) {
            restoreFilter(ctx);
            return;
        }
        // Только PendingIntent кнопки уведомления. su, settings и dumpsys здесь нельзя:
        // они держат system_server, и шторка замирает на несколько секунд.
        int hit = LumenNotificationListener.clickFirst(new LumenNotificationListener.TitleTest() {
            @Override
            public boolean matches(String title) {
                return isDisableTitle(title);
            }
        }, new LumenNotificationListener.TitleTest() {
            @Override
            public boolean matches(String title) {
                return isEnableTitle(title);
            }
        });
        if (hit == 1) {
            State mode = readCached(ctx);
            remember(ctx, mode.sleeping, false, mode.automatic);
            rememberPause(ctx, System.currentTimeMillis() + PAUSE_MS, false);
            setMaster(ctx, false);
            PauseClock.schedule(ctx);
            return;
        }
        if (hit == 2) {
            State mode = readCached(ctx);
            remember(ctx, mode.sleeping, true, mode.automatic);
            rememberPause(ctx, 0L, false);
            setMaster(ctx, false);
            PauseClock.cancel(ctx);
            return;
        }
        Log.w(TAG, "в уведомлении нет Disable/Enable, мастер-режим не меняю");
    }

    /**
     * Мгновенная подпись, пока кнопка уведомления ещё в пути.
     * turnOn — плитка сразу «Вкл.», иначе сразу «60 мин».
     */
    public static State previewPower(State base, boolean turnOn) {
        if (turnOn) {
            return new State(true, base.sleeping, true, base.automatic, true, "", 0);
        }
        return new State(true, base.sleeping, false, base.automatic, true, "", 60);
    }

    public static State readState(Context ctx) {
        if (!isInstalled(ctx)) {
            return new State(false, false, false, false, true, "missing", 0);
        }
        // Кнопки уведомления не отличают Automatic от температуры: только prefs и кэш.
        return readCached(ctx);
    }

    /**
     * Состояние для подписи. dumpsys notification отсюда не зовётся:
     * дамп всех уведомлений блокирует system_server, и шторка замирает.
     * Кнопки берём у уже подключённого слушателя. Чужие prefs — не чаще раза в 20 секунд.
     */
    public static void probe(Context ctx) {
        synchronized (PROBE_LOCK) {
            probeLocked(ctx);
        }
    }

    private static long lastPrefAt;

    private static void probeLocked(Context ctx) {
        if (!isInstalled(ctx)) {
            return;
        }
        if (!LumenNotificationListener.isConnected()) {
            ensureListener(ctx);
        }
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        // Только что нажали плитку. Старый слепок кнопок не должен стереть «60 мин».
        if (System.currentTimeMillis() - sp.getLong(KEY_AT, 0L) < 3000L) {
            return;
        }
        Buttons live = new Buttons();
        applyTitles(live, LumenNotificationListener.titles);
        long now = System.currentTimeMillis();
        PrefHint hint = null;
        if (now - lastPrefAt > 20000L) {
            lastPrefAt = now;
            hint = readPrefHint();
        }
        if (hint != null) {
            // Пока ждали su, плитку могли нажать. Старый ответ prefs тогда не пишем.
            if (System.currentTimeMillis() - sp.getLong(KEY_AT, 0L) < 3000L) {
                return;
            }
        }
        long pauseUntil = sp.getLong(KEY_PAUSE_UNTIL, 0L);
        State cached = readCached(ctx);
        boolean sleeping = hint != null && hint.known ? hint.sleeping : cached.sleeping;
        boolean automatic = hint != null && hint.known ? hint.automatic : cached.automatic;

        if (live.disable != null && live.enable == null) {
            // Кнопка Disable в старом слепке ещё видна, хотя пауза уже началась. Не стирать отсчёт.
            boolean snapFresh = LumenNotificationListener.updatedAt > sp.getLong(KEY_AT, 0L);
            if (pauseUntil > now && !snapFresh) {
                return;
            }
            remember(ctx, sleeping, true, automatic);
            rememberPause(ctx, 0L, false);
            setMaster(ctx, false);
            PauseClock.cancel(ctx);
            return;
        }
        if (live.enable != null && live.disable == null) {
            boolean masterOff = hint != null && hint.known && !hint.enabled;
            if (masterOff) {
                remember(ctx, cached.sleeping, false, cached.automatic);
                rememberPause(ctx, 0L, false);
                setMaster(ctx, true);
                PauseClock.cancel(ctx);
            } else if (pauseUntil > now) {
                remember(ctx, sleeping, false, automatic);
            } else {
                remember(ctx, sleeping, false, automatic);
                rememberPause(ctx, 0L, true);
                setMaster(ctx, false);
                PauseClock.cancel(ctx);
            }
            return;
        }
        if (hint != null && hint.known && pauseUntil <= now) {
            if (!hint.enabled) {
                remember(ctx, cached.sleeping, false, cached.automatic);
                setMaster(ctx, true);
            } else {
                remember(ctx, hint.sleeping, true, hint.automatic);
                rememberPause(ctx, 0L, false);
                setMaster(ctx, false);
            }
        }
    }

    /**
     * Долгое нажатие плитки «CF.lumen».
     * Если фильтр уже выключен совсем — вернуть последний режим.
     * Иначе строка disabled;-3. Ночь, день и автомат при этом не забываются:
     * иначе короткое нажатие не знает, что включать обратно.
     */
    public static void disableMaster(Context ctx) {
        if (isMasterOff(readCached(ctx))) {
            restoreFilter(ctx);
            return;
        }
        Spec spec = loadSpec();
        Log.i(TAG, "мастер выкл → " + spec.disable);
        State mode = readCached(ctx);
        if (sendFilter(ctx, spec.disable)) {
            remember(ctx, mode.sleeping, false, mode.automatic);
            rememberPause(ctx, 0L, false);
            setMaster(ctx, true);
            PauseClock.cancel(ctx);
        }
        refreshTiles(ctx);
    }

    /**
     * Снять мастер-режим Disabled. Кнопка Enable в уведомлении этого не делает:
     * она снимает только паузу на 60 минут. Сюда уходит последняя строка фильтра.
     */
    public static void restoreFilter(Context ctx) {
        State mode = readCached(ctx);
        Spec spec = loadSpec();
        String filter = mode.automatic ? spec.automatic : (mode.sleeping ? spec.sleep : spec.wake);
        Log.i(TAG, "вернуть фильтр → " + filter);
        if (sendFilter(ctx, filter)) {
            remember(ctx, mode.sleeping, true, mode.automatic);
            rememberPause(ctx, 0L, false);
            setMaster(ctx, false);
        }
        refreshTiles(ctx);
    }

    public static boolean isMasterOff(State state) {
        if (state == null || !state.known || state.enabled || state.pauseMinutes > 0) {
            return false;
        }
        // «Пауза» — это 60 минут без нашего отсчёта. Всё остальное «выключено» —
        // мастер-режим. Кнопка Enable его не снимает.
        return !"pause".equals(state.detail);
    }

    /** Запасной вход в окно CF.lumen. Долгое нажатие плитки сюда больше не ведёт. */
    public static void openOptions(Context ctx) {
        if (clickOptions()) {
            return;
        }
        Spec spec = loadSpec();
        if (spec.options.length() > 0) {
            ComponentName forced = ComponentName.unflattenFromString(spec.options);
            if (forced != null && startComponent(ctx, forced)) {
                return;
            }
            Log.w(TAG, "options из conf не открылся: " + spec.options);
        }
        ComponentName best = pickOptionsActivity(ctx);
        if (best != null && startComponent(ctx, best)) {
            return;
        }
        if (!startComponent(ctx, MAIN_ACTIVITY)) {
            Log.e(TAG, "не удалось открыть CF.lumen");
        }
    }

    private static boolean startComponent(Context ctx, ComponentName who) {
        Intent intent = new Intent();
        intent.setComponent(who);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        try {
            ctx.startActivity(intent);
            Log.i(TAG, "открыто " + who.flattenToShortString());
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "startActivity не вышел, пробую su am start", t);
        }
        RootShell.Result r = RootShell.run(
                "am start -n " + RootShell.quote(who.flattenToShortString()),
                6000L);
        Log.i(TAG, "am start code=" + r.code + " " + oneLine(r.out));
        return r.ok;
    }

    private static ComponentName pickOptionsActivity(Context ctx) {
        try {
            PackageInfo info = ctx.getPackageManager().getPackageInfo(
                    LUMEN_PKG, PackageManager.GET_ACTIVITIES);
            if (info.activities == null) {
                return null;
            }
            ActivityInfo winner = null;
            int best = Integer.MIN_VALUE;
            for (int i = 0; i < info.activities.length; i++) {
                ActivityInfo a = info.activities[i];
                if (a == null || !a.exported) {
                    continue;
                }
                int score = scoreActivity(a.name);
                if (score > best) {
                    best = score;
                    winner = a;
                }
            }
            if (winner == null) {
                return null;
            }
            return new ComponentName(winner.packageName, winner.name);
        } catch (Throwable t) {
            Log.w(TAG, "список activity CF.lumen недоступен", t);
            return null;
        }
    }

    /**
     * Чем выше, тем ближе к экрану Options.
     * MainActivity — запасной вход: у CF.lumen меню Options живёт на главном экране.
     */
    private static int scoreActivity(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        int score = 0;
        if (n.contains("remotecontrol") || n.contains("filterselect")) {
            score -= 200;
        }
        if (n.contains("option")) {
            score += 100;
        }
        if (n.contains("setting") || n.contains("preference")) {
            score += 80;
        }
        if (n.contains("menu")) {
            score += 40;
        }
        if (n.endsWith(".mainactivity") || n.endsWith(".main")) {
            score += 30;
        }
        if (n.contains("alias")) {
            score -= 5;
        }
        return score;
    }

    private static boolean sendFilter(Context ctx, String spec) {
        Log.i(TAG, "фильтр → " + spec);
        // Явный broadcast с Bundle. sendBroadcast не кидает исключение, даже если приёмник молчит.
        boolean sent = fireExplicit(ctx, FIRE_RECEIVER, spec);
        // Один root am на известный приёмник. Команда абсолютная, повтор того же фильтра безопасен.
        boolean rooted = fireRootKnown(spec);
        if (!sent && !rooted) {
            Log.e(TAG, "ни один канал не принял фильтр " + spec);
        }
        return sent || rooted;
    }

    private static boolean fireExplicit(Context ctx, ComponentName who, String spec) {
        try {
            Intent intent = buildFire(spec);
            intent.setComponent(who);
            ctx.sendBroadcast(intent);
            Log.i(TAG, "broadcast → " + who.flattenToShortString());
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "явный broadcast не ушёл", t);
            return false;
        }
    }

    private static boolean fireRootKnown(String spec) {
        String cmd = "am broadcast --include-stopped-packages --receiver-include-background --receiver-foreground"
                + " -n " + RootShell.quote(FIRE_RECEIVER.flattenToShortString())
                + " -a " + ACTION_FIRE
                + " --es " + EXTRA_FILTER + " " + RootShell.quote(spec)
                + " --es " + EXTRA_BLURB + " " + RootShell.quote(blurbFor(spec));
        RootShell.Result r = RootShell.run(cmd, 7000L);
        Log.i(TAG, "su am explicit code=" + r.code + " " + oneLine(r.out));
        return r.ok;
    }

    private static Intent buildFire(String spec) {
        Intent intent = new Intent(ACTION_FIRE);
        String blurb = blurbFor(spec);
        Bundle bundle = new Bundle();
        bundle.putString(EXTRA_FILTER, spec);
        bundle.putString(EXTRA_BLURB, blurb);
        // Как шлёт Tasker: значение лежит ВНУТРИ extra BUNDLE.
        intent.putExtra(EXTRA_BUNDLE, bundle);
        // Дубль на корне Intent: часть сборок читает extra напрямую, am --es умеет только так.
        intent.putExtra(EXTRA_FILTER, spec);
        intent.putExtra(EXTRA_BLURB, blurb);
        // 0x01000000 = FLAG_RECEIVER_INCLUDE_BACKGROUND, в SDK он скрыт (@hide).
        intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES
                | 0x01000000
                | Intent.FLAG_RECEIVER_FOREGROUND);
        return intent;
    }

    /** Подписи из дампа Tasker. Незнакомый фильтр уходит как есть, без хвоста ;0. */
    private static String blurbFor(String spec) {
        String head = spec == null ? "" : spec.trim().toLowerCase(Locale.US);
        int semi = head.indexOf(';');
        if (semi >= 0) {
            head = head.substring(0, semi);
        }
        if ("red".equals(head) || head.startsWith("red")) {
            return "[ Filter: Red ]";
        }
        if (head.startsWith("k:")) {
            String kelvin = head.substring(2);
            return "[ Filter: Temperature: " + kelvin + " K ]";
        }
        if ("auto".equals(head)) {
            return "[ Filter: Automatic ]";
        }
        if (head.startsWith("disabled") || "off".equals(head)) {
            return "[ Filter: Disabled ]";
        }
        return spec == null ? "" : spec;
    }

    private static List<ComponentName> findFireReceivers(Context ctx) {
        ArrayList<ComponentName> out = new ArrayList<ComponentName>();
        out.add(FIRE_RECEIVER);
        try {
            Intent query = new Intent(ACTION_FIRE);
            query.setPackage(LUMEN_PKG);
            List<ResolveInfo> list;
            try {
                // MATCH_ALL видит и неэкспортированные. На части прошивок обычное приложение
                // получает SecurityException — тогда повторяем запрос без флага.
                list = ctx.getPackageManager().queryBroadcastReceivers(
                        query, PackageManager.MATCH_ALL);
            } catch (Throwable denied) {
                list = ctx.getPackageManager().queryBroadcastReceivers(query, 0);
            }
            if (list != null) {
                for (int i = 0; i < list.size(); i++) {
                    ResolveInfo info = list.get(i);
                    if (info == null || info.activityInfo == null) {
                        continue;
                    }
                    ComponentName who = new ComponentName(
                            info.activityInfo.packageName, info.activityInfo.name);
                    if (!who.equals(FIRE_RECEIVER)) {
                        out.add(who);
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "queryBroadcastReceivers не удался", t);
        }
        Log.i(TAG, "приёмников FIRE_SETTING: " + out.size());
        return out;
    }

    /** Кнопка Options из уведомления: startActivity, не broadcast. */
    private static boolean clickOptions() {
        return LumenNotificationListener.click(new LumenNotificationListener.TitleTest() {
            @Override
            public boolean matches(String title) {
                if (title == null) {
                    return false;
                }
                String t = title.toLowerCase(Locale.US);
                return t.contains("option") || t.contains("настрой");
            }
        });
    }

    private static final class Buttons {
        String sleep;
        String wake;
        String disable;
        String enable;
    }

    private static void applyTitles(Buttons b, String[] titles) {
        if (titles == null) {
            return;
        }
        for (int i = 0; i < titles.length; i++) {
            String title = titles[i];
            if (title == null || title.length() == 0) {
                continue;
            }
            if (isWakeTitle(title)) {
                b.wake = title;
            } else if (isSleepTitle(title)) {
                b.sleep = title;
            } else if (isEnableTitle(title)) {
                b.enable = title;
            } else if (isDisableTitle(title)) {
                b.disable = title;
            }
        }
    }

    private static boolean isSleepTitle(String title) {
        String t = title.toLowerCase(Locale.US);
        if (t.contains("wake") || t.contains("sundown")) {
            return false;
        }
        return t.contains("sleep") || t.contains("сон");
    }

    private static boolean isWakeTitle(String title) {
        String t = title.toLowerCase(Locale.US);
        return t.contains("wake") || t.contains("sundown") || t.contains("пробуд");
    }

    private static boolean isDisableTitle(String title) {
        String t = title.toLowerCase(Locale.US);
        if (isSleepTitle(title) || isWakeTitle(title)) {
            return false;
        }
        return t.contains("disable") || t.contains("выкл") || "off".equals(t);
    }

    private static boolean isEnableTitle(String title) {
        String t = title.toLowerCase(Locale.US);
        if (isSleepTitle(title) || isWakeTitle(title) || isDisableTitle(title)) {
            return false;
        }
        return t.contains("enable") || t.contains("вкл") || "on".equals(t);
    }

    private static final class PrefHint {
        boolean known;
        boolean sleeping;
        boolean enabled;
        boolean automatic;
        String detail = "";
    }

    /**
     * Грубое чтение состояния из shared_prefs. Ключи вроде sleep_wake_alarm — это НАСТРОЙКИ,
     * не текущий режим, их пропускаем. Координаты в дамп и в лог не пишем.
     */
    private static PrefHint readPrefHint() {
        PrefHint hint = new PrefHint();
        RootShell.Result r = RootShell.run(
                "cat /data/data/" + LUMEN_PKG + "/shared_prefs/" + LUMEN_PKG + "_preferences.xml",
                5000L);
        if (!r.ok || r.out.length() == 0) {
            return hint;
        }
        String[] keys = new String[] {
                "filter_last", "master_mode", "master_filter", "master", "current_filter",
                "active_filter", "filter_mode", "mode", "sleeping", "is_sleeping", "in_sleep", "filter"
        };
        for (int i = 0; i < keys.length; i++) {
            String value = prefValue(r.out, keys[i]);
            if (value == null || value.length() == 0) {
                continue;
            }
            String raw = value.trim();
            String head = raw.toLowerCase(Locale.US);
            int semi = head.indexOf(';');
            if (semi >= 0) {
                head = head.substring(0, semi);
            }
            boolean classified = false;
            // Класс по токену ДО первой «;». «red;-3;0» — ночь, «auto;-3;0» — не день.
            if ("auto".equals(head) || head.startsWith("auto")) {
                hint.sleeping = false;
                hint.enabled = true;
                hint.automatic = true;
                classified = true;
            } else if ("red".equals(head) || head.startsWith("red")
                    || ("true".equals(head) && keys[i].contains("sleep"))) {
                hint.sleeping = true;
                hint.enabled = true;
                hint.automatic = false;
                classified = true;
            } else if (head.startsWith("disabled") || "off".equals(head) || "none".equals(head)
                    || ("false".equals(head) && (keys[i].contains("enable") || "master".equals(keys[i])))) {
                hint.sleeping = false;
                hint.enabled = false;
                hint.automatic = false;
                classified = true;
            } else if (head.startsWith("k:") || head.startsWith("sundown") || "true".equals(head)) {
                hint.sleeping = false;
                hint.enabled = true;
                hint.automatic = false;
                classified = true;
            }
            if (classified) {
                hint.known = true;
                hint.detail = keys[i] + "=" + value;
                return hint;
            }
        }
        return hint;
    }

    /** Достаёт значение <string|boolean|int name="key" ...> без XML-парсера. */
    private static String prefValue(String xml, String key) {
        String mark = "name=\"" + key + "\"";
        int at = xml.indexOf(mark);
        if (at < 0) {
            return null;
        }
        int tagStart = xml.lastIndexOf('<', at);
        int tagEnd = xml.indexOf('>', at);
        if (tagStart < 0 || tagEnd < 0) {
            return null;
        }
        String tag = xml.substring(tagStart, tagEnd + 1);
        int valueAttr = tag.indexOf("value=\"");
        if (valueAttr >= 0) {
            int v0 = valueAttr + 7;
            int v1 = tag.indexOf('"', v0);
            if (v1 > v0) {
                return tag.substring(v0, v1);
            }
        }
        if (tag.contains("/>")) {
            return "";
        }
        int close = xml.indexOf('<', tagEnd + 1);
        if (close > tagEnd) {
            return xml.substring(tagEnd + 1, close).trim();
        }
        return null;
    }

    private static void ensureListener(Context ctx) {
        if (listenerEnsured || LumenNotificationListener.isConnected()) {
            listenerEnsured = true;
            if (LumenNotificationListener.isConnected()) {
                return;
            }
            try {
                NotificationListenerService.requestRebind(
                        new ComponentName(ctx, LumenNotificationListener.class));
            } catch (Throwable t) {
                Log.w(TAG, "requestRebind", t);
            }
            return;
        }
        String component = new ComponentName(ctx, LumenNotificationListener.class).flattenToString();
        RootShell.run("cmd notification allow_listener " + RootShell.quote(component), 8000L);
        RootShell.Result cur = RootShell.run("settings get secure enabled_notification_listeners", 12000L);
        String now = cur.out == null ? "" : cur.out.trim();
        if ("null".equals(now)) {
            now = "";
        }
        if (now.contains(component)) {
            listenerEnsured = true;
            NotificationListenerService.requestRebind(
                    new ComponentName(ctx, LumenNotificationListener.class));
            return;
        }
        String next = now.length() == 0 ? component : now + ":" + component;
        RootShell.Result put = RootShell.run(
                "settings put secure enabled_notification_listeners " + RootShell.quote(next),
                15000L);
        Log.i(TAG, "выдача слушателя уведомлений code=" + put.code);
        listenerEnsured = put.ok || now.contains(component);
        try {
            NotificationListenerService.requestRebind(
                    new ComponentName(ctx, LumenNotificationListener.class));
        } catch (Throwable t) {
            Log.w(TAG, "requestRebind", t);
        }
    }

    private static void remember(Context ctx, boolean sleeping, boolean enabled, boolean automatic) {
        // commit, не apply: плитка читает кэш сразу после нажатия, apply ещё не успевает.
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_SLEEP, sleeping)
                .putBoolean(KEY_ENABLED, enabled)
                .putBoolean(KEY_AUTO, automatic)
                .putBoolean(KEY_KNOWN, true)
                .putLong(KEY_AT, System.currentTimeMillis())
                .commit();
    }

    /** Момент конца паузы. 0 — отсчёта нет. Будильник читает это, а не копит тики. */
    public static long pauseUntil(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getLong(KEY_PAUSE_UNTIL, 0L);
    }

    /** Минуты вышли: записать «фильтр снова включён», чтобы следующий тик не крутился вечно. */
    public static void finishPauseIfElapsed(Context ctx) {
        long until = pauseUntil(ctx);
        if (until <= 0L || until > System.currentTimeMillis()) {
            return;
        }
        State cached = readCached(ctx);
        remember(ctx, cached.sleeping, true, cached.automatic);
        rememberPause(ctx, 0L, false);
        setMaster(ctx, false);
    }

    private static void setMaster(Context ctx, boolean master) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_MASTER, master)
                .commit();
    }

    /** until == 0 сбрасывает отсчёт. temp — пауза есть, а минут мы не знаем. */
    private static void rememberPause(Context ctx, long until, boolean temp) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit()
                .putLong(KEY_PAUSE_UNTIL, until)
                .putBoolean(KEY_TEMP, temp)
                .commit();
    }

    private static State readCached(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        long until = sp.getLong(KEY_PAUSE_UNTIL, 0L);
        boolean enabled = sp.getBoolean(KEY_ENABLED, false);
        int mins = 0;
        String detail = "";
        if (until > now) {
            mins = (int) ((until - now + 59999L) / 60000L);
            if (mins < 1) {
                mins = 1;
            }
            if (mins > 60) {
                mins = 60;
            }
            enabled = false;
        } else if (until > 0) {
            // Минуты кончились. CF.lumen включает фильтр сам, подпись не должна врать «Откл.».
            enabled = true;
        } else if (!enabled && sp.getBoolean(KEY_TEMP, false)) {
            detail = "pause";
        } else if (sp.getBoolean(KEY_MASTER, false)) {
            enabled = false;
            detail = "master";
        }
        return new State(
                isInstalled(ctx),
                sp.getBoolean(KEY_SLEEP, false),
                enabled,
                sp.getBoolean(KEY_AUTO, false),
                sp.getBoolean(KEY_KNOWN, false),
                detail,
                mins);
    }

    public static boolean isInstalled(Context ctx) {
        try {
            ctx.getPackageManager().getPackageInfo(LUMEN_PKG, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void refreshTiles(Context ctx) {
        try {
            TileService.requestListeningState(ctx,
                    new ComponentName(ctx, ScreenTileService.class));
            TileService.requestListeningState(ctx,
                    new ComponentName(ctx, PowerTileService.class));
        } catch (Throwable t) {
            Log.w(TAG, "requestListeningState", t);
        }
    }

    /**
     * Разбор /sdcard/lumen-qs.conf. Строки key=value, # — комментарий.
     * Ключи: sleep, wake, disable, enable, automatic, options.
     * Кэш 30 секунд: tap не должен каждый раз ждать su.
     */
    public static Spec loadSpec() {
        long now = System.currentTimeMillis();
        Spec hit = specCache;
        if (hit != null && now - specCacheAt < 30000L) {
            return hit;
        }
        synchronized (PROBE_LOCK) {
            hit = specCache;
            if (hit != null && System.currentTimeMillis() - specCacheAt < 30000L) {
                return hit;
            }
            Spec loaded = readSpecFile();
            specCache = loaded;
            specCacheAt = System.currentTimeMillis();
            return loaded;
        }
    }

    private static Spec readSpecFile() {
        String sleep = "red;-3";
        String wake = "k:2700;-3";
        String disable = "disabled;-3";
        String enable = "auto;-3";
        String automatic = "auto;-3";
        String options = "";
        RootShell.Result r = RootShell.run("cat " + CONF_PATH, 3000L);
        if (r.ok) {
            String[] lines = r.out.split("\n");
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                if (line.length() == 0 || line.charAt(0) == '#') {
                    continue;
                }
                int eq = line.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = line.substring(0, eq).trim().toLowerCase(Locale.US);
                String value = line.substring(eq + 1).trim();
                if ("sleep".equals(key)) {
                    sleep = value;
                } else if ("wake".equals(key)) {
                    wake = value;
                } else if ("disable".equals(key)) {
                    disable = value;
                } else if ("enable".equals(key)) {
                    enable = value;
                } else if ("automatic".equals(key) || "auto".equals(key)) {
                    automatic = value;
                } else if ("options".equals(key)) {
                    options = value;
                }
            }
        }
        return new Spec(sleep, wake, disable, enable, automatic, options);
    }

    /** Первая строка ответа su, обрезанная, чтобы logcat не разъехался. */
    private static String oneLine(String raw) {
        if (raw == null) {
            return "";
        }
        String flat = raw.replace('\n', ' ').trim();
        if (flat.length() > 180) {
            return flat.substring(0, 180);
        }
        return flat;
    }
}
