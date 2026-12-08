package eu.chainfire.lumen.qs;

import android.app.Notification;
import android.app.PendingIntent;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.lang.ref.WeakReference;

/**
 * Слушатель уведомлений CF.lumen (NotificationListenerService).
 *
 * У Pro-версии в шторке есть кнопки Enable, Disable, Sleep, Wake, Options.
 * Это PendingIntent самого CF.lumen. actionIntent.send() повторяет палец,
 * без угадывания координат и без своего интерфейса.
 *
 * Доступ выдаёт LumenBridge через root, один раз, не на каждое нажатие:
 *   cmd notification allow_listener
 *   settings put secure enabled_notification_listeners
 * Своего экрана для этого нет.
 *
 * Когда фильтр выключен или стоит пауза, в уведомлении Enable и Options.
 * Пока фильтр работает — Disable, Sleep или Wake, Options.
 * Disable гасит фильтр на 60 минут. Это не мастер-режим Disabled.
 */
public final class LumenNotificationListener extends NotificationListenerService {

    static final String TAG = "LumenQS";

    private static WeakReference<LumenNotificationListener> current =
            new WeakReference<LumenNotificationListener>(null);

    /** Заголовки кнопок последнего уведомления CF.lumen. Нужны, чтобы выбрать, что жать. */
    static volatile String[] titles = new String[0];
    static volatile long updatedAt = 0L;

    @Override
    public void onListenerConnected() {
        current = new WeakReference<LumenNotificationListener>(this);
        refreshSnapshot();
        Log.i(TAG, "слушатель уведомлений подключен");
    }

    @Override
    public void onListenerDisconnected() {
        LumenNotificationListener self = current.get();
        if (self == this) {
            current = new WeakReference<LumenNotificationListener>(null);
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn != null && LumenBridge.LUMEN_PKG.equals(sbn.getPackageName())) {
            refreshSnapshot();
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null && LumenBridge.LUMEN_PKG.equals(sbn.getPackageName())) {
            refreshSnapshot();
        }
    }

    static boolean isConnected() {
        return current.get() != null;
    }

    /**
     * Нажать первую кнопку, чей заголовок подходит под предикат.
     * Вызывается с фонового потока плитки.
     */
    static boolean click(TitleTest test) {
        return clickFirst(test, null) == 1;
    }

    /**
     * Один обход активных уведомлений.
     * Сначала first, если такой кнопки нет — second.
     * Возвращает 1, 2 или 0. Второй проход к system_server не делается:
     * лишний binder на открытой шторке ощущается как зависание.
     */
    static int clickFirst(TitleTest first, TitleTest second) {
        LumenNotificationListener svc = current.get();
        if (svc == null) {
            return 0;
        }
        try {
            StatusBarNotification[] all = svc.getActiveNotifications();
            if (all == null) {
                return 0;
            }
            PendingIntent later = null;
            String laterTitle = "";
            for (int i = 0; i < all.length; i++) {
                StatusBarNotification sbn = all[i];
                if (sbn == null || !LumenBridge.LUMEN_PKG.equals(sbn.getPackageName())) {
                    continue;
                }
                Notification n = sbn.getNotification();
                if (n == null || n.actions == null) {
                    continue;
                }
                for (int a = 0; a < n.actions.length; a++) {
                    Notification.Action action = n.actions[a];
                    if (action == null || action.actionIntent == null) {
                        continue;
                    }
                    String title = action.title == null ? "" : action.title.toString();
                    if (first != null && first.matches(title)) {
                        action.actionIntent.send();
                        Log.i(TAG, "нажата кнопка уведомления: " + title);
                        return 1;
                    }
                    if (second != null && later == null && second.matches(title)) {
                        later = action.actionIntent;
                        laterTitle = title;
                    }
                }
            }
            if (later != null) {
                later.send();
                Log.i(TAG, "нажата кнопка уведомления: " + laterTitle);
                return 2;
            }
        } catch (Throwable t) {
            Log.w(TAG, "кнопка уведомления не нажалась", t);
        }
        return 0;
    }

    private void refreshSnapshot() {
        try {
            StatusBarNotification[] all = getActiveNotifications();
            String[] found = new String[0];
            if (all != null) {
                for (int i = 0; i < all.length; i++) {
                    StatusBarNotification sbn = all[i];
                    if (sbn == null || !LumenBridge.LUMEN_PKG.equals(sbn.getPackageName())) {
                        continue;
                    }
                    Notification n = sbn.getNotification();
                    if (n == null) {
                        continue;
                    }
                    if (n.actions != null) {
                        found = new String[n.actions.length];
                        for (int a = 0; a < n.actions.length; a++) {
                            Notification.Action action = n.actions[a];
                            found[a] = action == null || action.title == null
                                    ? ""
                                    : action.title.toString();
                        }
                    }
                }
            }
            titles = found;
            updatedAt = System.currentTimeMillis();
        } catch (Throwable t) {
            Log.w(TAG, "слепок уведомления не обновился", t);
        }
    }

    interface TitleTest {
        boolean matches(String title);
    }
}
