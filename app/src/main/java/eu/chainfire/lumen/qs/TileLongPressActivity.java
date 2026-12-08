package eu.chainfire.lumen.qs;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.util.Log;

/**
 * Прокси долгого нажатия.
 * SystemUI кладёт в extra COMPONENT_NAME, какую плитку держали.
 * «Экран» → мастер-режим Automatic.
 * «CF.lumen» → выключить фильтр совсем. Если он уже выключен совсем, удержание включает его обратно.
 *
 * Окна нет (Theme.NoDisplay). setContentView вызывать нельзя.
 */
public final class TileLongPressActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final Context app = getApplicationContext();
        if (isScreenTile(getIntent())) {
            Thread worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        LumenBridge.setAutomatic(app);
                    } catch (Throwable t) {
                        Log.e(LumenBridge.TAG, "auto", t);
                    }
                }
            }, "lumen-auto");
            worker.start();
        } else {
            Thread worker = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        LumenBridge.disableMaster(app);
                    } catch (Throwable t) {
                        Log.e(LumenBridge.TAG, "мастер выкл", t);
                    }
                }
            }, "lumen-master-off");
            worker.start();
        }
        finish();
        overridePendingTransition(0, 0);
    }

    /** true, если долго держали плитку ночь/день, а не вкл/выкл. */
    private static boolean isScreenTile(Intent intent) {
        if (intent == null) {
            return false;
        }
        String blob = "";
        try {
            ComponentName who;
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                who = intent.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME, ComponentName.class);
            } else {
                who = intent.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME);
            }
            if (who != null) {
                blob = who.flattenToString();
            }
        } catch (Throwable ignored) {
        }
        if (blob.length() == 0) {
            String flat = intent.getStringExtra(Intent.EXTRA_COMPONENT_NAME);
            if (flat != null) {
                blob = flat;
            }
        }
        Bundle extras = intent.getExtras();
        if (extras != null) {
            for (String key : extras.keySet()) {
                Object value = extras.get(key);
                if (value != null) {
                    blob = blob + " " + value;
                }
            }
        }
        Log.i(LumenBridge.TAG, "долгое нажатие: " + blob);
        return blob.contains("ScreenTileService");
    }
}
