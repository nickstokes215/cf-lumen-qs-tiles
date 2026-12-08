package eu.chainfire.lumen.qs;

import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;

/**
 * Плитка ночь/день.
 * Короткое нажатие — красный фильтр или температура 2700 K.
 * Долгое нажатие — TileLongPressActivity ставит мастер-режим Automatic (auto;-3).
 *
 * Заголовок всегда «Экран». Подпись: «Ночь», «День» или «Авто».
 * Значок отдельно от подписи: день — солнце, ночь — полная луна, авто — месяц.
 * Месяц не копия полумесяца плитки «CF.lumen»: тот толще и смотрит в другую сторону.
 * STATE_ACTIVE — ночь. STATE_INACTIVE — день или авто.
 * STATE_UNAVAILABLE — CF.lumen не установлен.
 * Метку плитки менять нельзя: OxygenOS выкидывает её из шторки.
 */
public final class ScreenTileService extends TileService {

    private final Handler main = new Handler(Looper.getMainLooper());
    private long lastClick;

    @Override
    public void onStartListening() {
        publish(LumenBridge.readState(this));
        final android.content.Context app = getApplicationContext();
        Thread probe = new Thread(new Runnable() {
            @Override
            public void run() {
                LumenBridge.probe(app);
                final LumenBridge.State state = LumenBridge.readState(app);
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        publish(state);
                    }
                });
            }
        }, "lumen-probe-sleep");
        probe.start();
    }

    @Override
    public void onClick() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastClick < 450L) {
            return;
        }
        lastClick = now;
        final TileService self = this;
        Thread worker = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    LumenBridge.toggleSleep(self.getApplicationContext());
                } catch (Throwable t) {
                    Log.e(LumenBridge.TAG, "toggleSleep", t);
                }
                final LumenBridge.State state = LumenBridge.readState(self.getApplicationContext());
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        publish(state);
                    }
                });
            }
        }, "lumen-sleep");
        worker.start();
    }

    private void publish(LumenBridge.State state) {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        tile.setIcon(Icon.createWithResource(this, iconFor(state)));
        tile.setLabel(getString(R.string.tile_screen_label));
        if (!state.installed) {
            tile.setState(Tile.STATE_UNAVAILABLE);
            setSubtitle(tile, getString(R.string.sub_missing));
        } else if (!state.known) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.sub_day));
        } else if (state.sleeping) {
            tile.setState(Tile.STATE_ACTIVE);
            setSubtitle(tile, getString(R.string.sub_night));
        } else if (state.automatic) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.sub_auto));
        } else {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.sub_day));
        }
        tile.updateTile();
    }

    /** День, ночь и авто — три разных значка. Пока состояние неизвестно, остаётся солнце. */
    private static int iconFor(LumenBridge.State state) {
        if (state.installed && state.known && state.sleeping) {
            return R.drawable.ic_tile_screen_night;
        }
        if (state.installed && state.known && state.automatic) {
            return R.drawable.ic_tile_screen_auto;
        }
        return R.drawable.ic_tile_screen;
    }

    private static void setSubtitle(Tile tile, String text) {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(text);
        }
    }
}
