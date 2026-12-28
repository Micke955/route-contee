package com.routecontee.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import java.text.Normalizer;
import java.util.Locale;

/** Atlas original « Le salon du conteur ». Illustrations symboliques, jamais de fausses photos. */
final class Illustration extends Drawable {
    private static Bitmap atlas;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Rect source;
    Illustration(Context context, int cell) {
        if (atlas == null) {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            atlas = BitmapFactory.decodeResource(context.getResources(), R.drawable.rc_illustrations, options);
        }
        int n = Math.max(0, Math.min(11, cell));
        source = new Rect(n % 4 * atlas.getWidth() / 4, n / 4 * atlas.getHeight() / 3,
                (n % 4 + 1) * atlas.getWidth() / 4, (n / 4 + 1) * atlas.getHeight() / 3);
    }
    @Override public void draw(Canvas canvas) {
        Rect b = getBounds();
        // Fit: conserver les proportions de chaque illustration, même dans une carte étroite.
        int side = Math.min(b.width(), b.height());
        Rect target = new Rect(b.centerX() - side / 2, b.centerY() - side / 2, b.centerX() + (side + 1) / 2, b.centerY() + (side + 1) / 2);
        canvas.drawBitmap(atlas, source, target, paint);
    }
    @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); invalidateSelf(); }
    @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); invalidateSelf(); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    static int forDepartment(String code) {
        if ("74 73 05 38 65".contains(code)) return 2;
        if ("85 17 29 22 56 50 76 14 44 2A 2B 06 83".contains(code)) return 3;
        if ("21 33 51 68 67 71".contains(code)) return 4;
        if ("42 59 62 69".contains(code)) return 5;
        if ("80 55 08".contains(code)) return 7;
        return 1;
    }
    static int forPlace(String name) {
        String s = Normalizer.normalize(name, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.FRANCE);
        if (s.matches(".*(memorial|bataille|guerre|camp |deport|resistan|catastroph|verdun|oradour).*")) return 7;
        if (s.matches(".*(mer|plage|phare|ile |ocean|marais|port ).*")) return 3;
        if (s.matches(".*(alpes|montagne|morillon|cluses|chamonix|sommet|glacier).*")) return 2;
        if (s.matches(".*(vigne|vin |champagne).*")) return 4;
        if (s.matches(".*(usine|industrie|manufacture|mine|acier).*")) return 5;
        if (s.contains("foret")) return 6;
        if (s.contains("chouette")) return 8;
        if (s.matches(".*(pont|canal|riviere|loire).*")) return 9;
        if (s.matches(".*(chateau|abbaye|cathedral|eglise|chapelle).*")) return 1;
        if (s.matches(".*(jardin|parc ).*")) return 11;
        return 10;
    }
}
