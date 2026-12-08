package eu.chainfire.lumen.qs;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.service.quicksettings.Tile;
import android.service.quicksettings.TileService;
import android.util.Log;

import java.lang.ref.WeakReference;

/**
 * Плитка питания CF.lumen.
 *
 * Короткое нажатие — пауза на 60 минут кнопкой уведомления, подпись «60 мин».
 * Если фильтр выключен совсем (подпись «Выкл.»), короткое нажатие включает его
 * обратно. Кнопка Enable этого не умеет, поэтому шлётся последняя строка фильтра.
 * Долгое нажатие выключает совсем. Повторное долгое нажатие включает обратно.
 * Заголовок всегда «CF.lumen». Метку менять нельзя: OxygenOS выкидывает плитку.
 */
public final class PowerTileService extends TileService {

    private static WeakReference<PowerTileService> current =
            new WeakReference<PowerTileService>(null);

    private final Handler main = new Handler(Looper.getMainLooper());
    private long lastClick;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            LumenBridge.State state = LumenBridge.readState(PowerTileService.this);
            publish(state);
            if (state.pauseMinutes > 0) {
                main.postDelayed(this, 20000L);
            }
        }
    };

    @Override
    public void onStartListening() {
        current = new WeakReference<PowerTileService>(this);
        final LumenBridge.State shown = LumenBridge.readState(this);
        publish(shown);
        main.removeCallbacks(tick);
        if (shown.pauseMinutes > 0) {
            main.postDelayed(tick, 20000L);
            PauseClock.schedule(this);
        }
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
                        if (state.pauseMinutes > 0) {
                            main.removeCallbacks(tick);
                            main.postDelayed(tick, 20000L);
                        }
                    }
                });
            }
        }, "lumen-probe-power");
        probe.start();
    }

    @Override
    public void onStopListening() {
        // Будильник здесь не отменять. Шторка закрылась — отсчёт должен идти дальше.
        main.removeCallbacks(tick);
    }

    /** Будильник паузы. Если плитка ещё жива, подпись обновляется сразу. */
    static void poke(Context ctx) {
        PowerTileService svc = current == null ? null : current.get();
        if (svc != null) {
            svc.main.post(new Runnable() {
                @Override
                public void run() {
                    svc.publish(LumenBridge.readState(svc));
                }
            });
        }
        try {
            TileService.requestListeningState(ctx, new ComponentName(ctx, PowerTileService.class));
        } catch (Throwable t) {
            Log.w(LumenBridge.TAG, "requestListeningState", t);
        }
    }

    @Override
    public void onClick() {
        long now = android.os.SystemClock.uptimeMillis();
        if (now - lastClick < 450L) {
            return;
        }
        lastClick = now;
        final LumenBridge.State before = LumenBridge.readState(this);
        if (before.installed && before.known) {
            boolean turnOn = before.pauseMinutes > 0 || !before.enabled || "pause".equals(before.detail);
            publish(LumenBridge.previewPower(before, turnOn));
        }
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
                        main.removeCallbacks(tick);
                        if (state.pauseMinutes > 0) {
                            main.postDelayed(tick, 20000L);
                        }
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
        } else if (state.pauseMinutes > 0) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.sub_pause, state.pauseMinutes));
        } else if ("pause".equals(state.detail)) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.sub_paused));
        } else if (LumenBridge.isMasterOff(state)) {
            tile.setState(Tile.STATE_INACTIVE);
            setSubtitle(tile, getString(R.string.sub_hard_off));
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
