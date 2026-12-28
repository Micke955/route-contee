package com.routecontee.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.MotionEvent;
import android.view.View;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** Contours départementaux locaux ; la liste propose la même sélection accessible. */
final class DepartmentMap extends View {
    private static final class Shape {
        final String code;
        final List<float[]> rings = new ArrayList<>();
        final Path path = new Path();
        final android.graphics.Region hit = new android.graphics.Region();
        Shape(String code) { this.code = code; }
    }
    private final List<Shape> shapes = new ArrayList<>();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Ui ui;
    private final Map<String, Integer> ready;
    private final Consumer<String> select;
    private String selected;
    private float downX, downY;
    DepartmentMap(Ui ui, String selected, Map<String, Integer> ready, Consumer<String> select) {
        super(ui.c); this.ui = ui; this.selected = selected; this.ready = ready; this.select = select;
        setContentDescription("Carte des départements. La liste donne accès aux mêmes lieux.");
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        try {
            JSONArray features = new JSONObject(StoryBook.read(ui.c, "departements-contours.json")).getJSONArray("features");
            for (int i = 0; i < features.length(); i++) {
                JSONObject feature = features.getJSONObject(i), geometry = feature.getJSONObject("geometry");
                Shape shape = new Shape(feature.getJSONObject("properties").getString("code"));
                JSONArray polys = geometry.getJSONArray("coordinates");
                if (geometry.getString("type").equals("Polygon")) polys = new JSONArray().put(polys);
                for (int j = 0; j < polys.length(); j++) {
                    JSONArray polygon = polys.getJSONArray(j);
                    for (int k = 0; k < polygon.length(); k++) {
                        JSONArray ring = polygon.getJSONArray(k); float[] points = new float[ring.length() * 2];
                        for (int n = 0; n < ring.length(); n++) { points[n * 2] = (float) ring.getJSONArray(n).getDouble(0); points[n * 2 + 1] = (float) ring.getJSONArray(n).getDouble(1); }
                        shape.rings.add(points);
                    }
                }
                shapes.add(shape);
            }
        } catch (IOException | org.json.JSONException ignored) { /* La liste demeure disponible. */ }
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        for (Shape s : shapes) {
            s.path.reset();
            for (float[] ring : s.rings) {
                for (int i = 0; i < ring.length; i += 2) {
                    float x = ui.dp(8) + (ring[i] + 5.2f) / 15 * (w - ui.dp(16));
                    float y = h - ui.dp(8) - (ring[i + 1] - 41.3f) / 10 * (h - ui.dp(16));
                    if (i == 0) s.path.moveTo(x, y); else s.path.lineTo(x, y);
                }
                s.path.close();
            }
            s.hit.setPath(s.path, new android.graphics.Region(0, 0, w, h));
        }
    }
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (Shape s : shapes) {
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(s.code.equals(selected) ? 0xFFFBBF24 : ready.getOrDefault(s.code, 0) > 0 ? 0xFF2D6A4F : ui.sun ? 0xFFDFE6E0 : 0xFF1C3B35);
            canvas.drawPath(s.path, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(ui.dp(.8f)); paint.setColor(ui.sun ? 0xFF54665F : 0xFF81988C);
            canvas.drawPath(s.path, paint);
        }
    }
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) { downX = event.getX(); downY = event.getY(); return true; }
        if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            if (Math.hypot(event.getX() - downX, event.getY() - downY) < ui.dp(12)) {
                for (Shape s : shapes) if (s.hit.contains((int) event.getX(), (int) event.getY())) { selected = s.code; select.accept(s.code); invalidate(); break; }
                performClick();
            }
            return true;
        }
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
