package eu.chainfire.lumen.qs;

import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;

/**
 * Плитка питания CF.lumen (вкл/выкл).
 *
 * Короткое нажатие жмёт кнопку уведомления CF.lumen.
 * Disable гасит фильтр на 60 минут, Enable снимает паузу. Мастер-режим Disabled
 * эта плитка не включает: строка disabled;-3 для этого не шлётся.
 * Долгое нажатие открывает его настройки (Options). Различает плитки
 * TileLongPressActivity: у «Экрана» долгое нажатие включает Automatic.
 *
 * Заголовок всегда «CF.lumen». Подпись «Вкл.» или «Откл.».
 * STATE_ACTIVE — фильтр включён. STATE_INACTIVE — выключен.
 * Метку менять нельзя: OxygenOS выкидывает плитку из шторки.
 */
public final class PowerTileService extends TileService {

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
        }, "lumen-probe-power");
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
                    LumenBridge.togglePower(self.getApplicationContext());
                } catch (Throwable t) {
                    Log.e(LumenBridge.TAG, "togglePower", t);
                }
                final LumenBridge.State state = LumenBridge.readState(self.getApplicationContext());
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        publish(state);
                    }
                });
            }
        }, "lumen-power");
        worker.start();
    }

    private void publish(LumenBridge.State state) {
        Tile tile = getQsTile();
        if (tile == null) {
            return;
        }
        tile.setIcon(Icon.createWithResource(this, R.drawable.ic_tile_power));
        tile.setLabel(getString(R.string.tile_power_label));
        if (!state.installed) {
            tile.setState(Tile.STATE_UNAVAILABLE);
            setSubtitle(tile, getString(R.string.sub_missing));
        } else if (!state.known) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.sub_off));
        } else if (state.enabled) {
            tile.setState(Tile.STATE_ACTIVE);
            setSubtitle(tile, getString(R.string.sub_on));
        } else {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.sub_off));
        }
        tile.updateTile();
    }

    private static void setSubtitle(Tile tile, String text) {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            tile.setSubtitle(text);
        }
    }
}
