package eu.chainfire.lumen.qs;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.app.Notification;
import android.util.Log;

import java.lang.ref.WeakReference;

/**
 * Слушатель уведомлений CF.lumen (NotificationListenerService).
 *
 * У Pro-версии в шторке есть кнопки Enable, Disable, Sleep, Wake, Options.
 * Это PendingIntent самого CF.lumen. actionIntent.send() повторяет палец,
 * без угадывания координат и без своего интерфейса.
 *
 * Доступ выдаёт LumenBridge через root:
 *   cmd notification allow_listener
 *   settings put secure enabled_notification_listeners
 * Своего экрана для этого нет.
 *
 * Когда фильтр выключен, в уведомлении только Enable и Options.
 * Поэтому «Ночь» и «День» в этом состоянии идут broadcast-ом, а не кнопкой.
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
        LumenNotificationListener svc = current.get();
        if (svc == null) {
            return false;
        }
        try {
            StatusBarNotification[] all = svc.getActiveNotifications();
            if (all == null) {
                return false;
            }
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
                    if (test.matches(title)) {
                        action.actionIntent.send();
                        Log.i(TAG, "нажата кнопка уведомления: " + title);
                        return true;
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "кнопка уведомления не нажалась", t);
        }
        return false;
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
