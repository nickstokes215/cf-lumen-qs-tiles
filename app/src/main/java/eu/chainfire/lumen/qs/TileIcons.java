package eu.chainfire.lumen.qs;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;

/**
 * Что: рисует значок плитки в новую картинку при каждом показе.
 * Зачем: OxygenOS запоминает Icon.createWithResource по номеру ресурса.
 *        Тот же файл после обновления пакета остаётся старой картинкой в шторке.
 * Когда: каждый publish() плитки «Экран».
 * Нельзя сломать: не возвращаться на createWithResource для этих трёх значков.
 *        Имена файлов тоже новые: старый номер ресурса шторка уже видела.
 */
public final class TileIcons {

    private TileIcons() {
    }

    static Icon fresh(Context ctx, int resId) {
        Drawable drawable = ctx.getDrawable(resId);
        float density = ctx.getResources().getDisplayMetrics().density;
        int px = Math.max(1, Math.round(24f * density));
        Bitmap bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        if (drawable != null) {
            drawable.setBounds(0, 0, px, px);
            drawable.draw(canvas);
        }
        return Icon.createWithBitmap(bitmap);
    }
}
