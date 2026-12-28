package com.routecontee.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Movie;
import android.os.SystemClock;
import android.view.View;
import java.io.InputStream;
import java.util.function.IntSupplier;

/** Le GIF validé est utilisé comme planche de poses : on ne lance jamais sa boucle libre. */
@SuppressWarnings("deprecation") // Movie permet de choisir la pose précise dès Android 8 (minSdk 26).
final class MascotView extends View {
    private final IntSupplier mouth;
    private final Movie sprite;
    private int previous = -1;

    static boolean enabled(Context context) {
        return context.getSharedPreferences("tour-options", 0).getBoolean("mascotte", true);
    }
    MascotView(Context context, IntSupplier mouth) {
        super(context);
        this.mouth = mouth;
        Movie image = null;
        try (InputStream input = context.getAssets().open("mascotte.gif")) {
            image = Movie.decodeStream(input);
        } catch (Exception ignored) { }
        sprite = image;
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (sprite == null || sprite.width() <= 0 || sprite.height() <= 0) return;
        int level = mouth.getAsInt();
        int pose = MascotMotion.frame(level, SystemClock.elapsedRealtime());
        if (pose != previous) {
            sprite.setTime(MascotMotion.gifTime(pose));
            previous = pose;
        }
        float scale = Math.min(getWidth() / (float)sprite.width(), getHeight() / (float)sprite.height());
        if (scale > 0) {
            int save = canvas.save();
            canvas.translate((getWidth() - sprite.width() * scale) / 2f, (getHeight() - sprite.height() * scale) / 2f);
            canvas.scale(scale, scale);
            sprite.draw(canvas, 0, 0);
            canvas.restoreToCount(save);
        }
        // Éteint, caché ou détaché : aucune boucle de rendu.
        if (isAttachedToWindow() && isShown() && getWindowVisibility() == VISIBLE)
            postInvalidateDelayed(level < 0 ? 250 : MascotMotion.WINDOW_MS);
    }
    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE) invalidate();
    }
}
