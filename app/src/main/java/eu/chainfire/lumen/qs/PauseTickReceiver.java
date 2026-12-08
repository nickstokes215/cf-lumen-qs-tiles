package eu.chainfire.lumen.qs;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Что: приёмник тика паузы и загрузки телефона.
 * Зачем: будильник и BOOT_COMPLETED приходят сюда, не в саму плитку.
 *        Плитка к этому моменту может быть уже убита системой.
 * Когда: раз в минуту, пока на плитке идёт отсчёт, и после перезагрузки,
 *        если пауза ещё не кончилась.
 * Нельзя сломать: действие тика не должно включать фильтр само.
 *        Оно только просит плитку заново прочитать часы.
 */
public final class PauseTickReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) {
            return;
        }
        String action = intent.getAction();
        if (!PauseClock.ACTION.equals(action)
                && !Intent.ACTION_BOOT_COMPLETED.equals(action)) {
            return;
        }
        PauseClock.onAlarm(context.getApplicationContext());
    }
}
