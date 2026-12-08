package eu.chainfire.lumen.qs;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

/**
 * Что: будильник, который раз в минуту будит плитку «CF.lumen», пока идёт пауза.
 * Зачем: подпись «60 мин» считается от момента нажатия, но шторка отпускает сервис
 *        и Handler в плитке умирает. Без будильника цифра застывает, пока шторку
 *        не откроют снова, и иногда не оживает даже тогда.
 * Когда: сразу после короткого нажатия Disable, при каждом тике и когда плитка
 *        снова начинает слушать, если пауза ещё не кончилась.
 * Нельзя сломать: будильник не отменять в onStopListening. Отмена только когда
 *        пауза снята или минуты вышли. Иначе отсчёт снова застынет при закрытой шторке.
 */
public final class PauseClock {

    static final String ACTION = "eu.chainfire.lumen.qs.PAUSE_TICK";

    private PauseClock() {
    }

    static void schedule(Context ctx) {
        LumenBridge.State state = LumenBridge.readState(ctx);
        if (state.pauseMinutes <= 0) {
            cancel(ctx);
            return;
        }
        long now = System.currentTimeMillis();
        long nextWall = (now / 60000L + 1L) * 60000L + 400L;
        long until = LumenBridge.pauseUntil(ctx);
        if (until > 0L && nextWall > until) {
            nextWall = until + 400L;
        }
        long delay = Math.max(1000L, nextWall - now);
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        try {
            am.setExactAndAllowWhileIdle(
                    AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    SystemClock.elapsedRealtime() + delay,
                    pending(ctx));
        } catch (Throwable exactDenied) {
            Log.w(LumenBridge.TAG, "точный будильник недоступен, ставлю обычный", exactDenied);
            try {
                am.setAndAllowWhileIdle(
                        AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + delay,
                        pending(ctx));
            } catch (Throwable ignored) {
                Log.w(LumenBridge.TAG, "будильник паузы не встал", ignored);
            }
        }
    }

    static void cancel(Context ctx) {
        AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
        if (am == null) {
            return;
        }
        try {
            am.cancel(pending(ctx));
        } catch (Throwable ignored) {
        }
    }

    /** Тик будильника и загрузка после перезагрузки. Минуты не копит: читает стенные часы. */
    static void onAlarm(Context ctx) {
        LumenBridge.finishPauseIfElapsed(ctx);
        LumenBridge.State state = LumenBridge.readState(ctx);
        if (state.pauseMinutes > 0) {
            schedule(ctx);
        } else {
            cancel(ctx);
        }
        PowerTileService.poke(ctx);
    }

    private static PendingIntent pending(Context ctx) {
        Intent intent = new Intent(ctx, PauseTickReceiver.class);
        intent.setAction(ACTION);
        return PendingIntent.getBroadcast(
                ctx,
                71,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
