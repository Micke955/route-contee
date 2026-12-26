package com.routecontee.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Tracé du trajet et arrêts numérotés, dessinés sans fond de carte : aucun réseau nécessaire. */
final class RouteMapView extends View {
    private static final double KY = 111.195, KX = KY * Math.cos(Math.toRadians(46.3));
    private static final double[][] ROUTE = SimulationRoute.MORILLON_SAINTE_HERMINE;

    private final Ui ui;
    private final StoryBook book;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<float[]> stops = new ArrayList<>(); // numéro, x, y
    private GestureDetector drag;
    private ScaleGestureDetector pinch;
    private Consumer<StoryBook.Entry> open;
    /** Centre de la vue en kilomètres et pixels par kilomètre ; 0 tant qu'elle n'est pas cadrée. */
    private double cx, cy, scale;
    private boolean whole;
    private int focus;
    private double[] car;
    int coveredRight, coveredBottom;

    RouteMapView(Ui ui, StoryBook book) {
        super(ui.c);
        this.ui = ui;
        this.book = book;
    }

    /** Petite carte fixe, centrée sur un lieu. */
    RouteMapView around(int number) {
        focus = number;
        NarrationLogic.Poi p = book.entries.get(number - 1).poi;
        cx = x(p.lon); cy = y(p.lat); scale = ui.dp(4.2f);
        setContentDescription("Carte : " + book.entries.get(number - 1).name + ", au kilomètre " + book.entries.get(number - 1).km);
        return this;
    }

    /** Carte à déplacer et à agrandir ; toucher un arrêt l'ouvre. */
    RouteMapView interactive(int current, Consumer<StoryBook.Entry> open) {
        focus = current;
        this.open = open;
        setContentDescription("Carte du trajet. La liste des récits donne les mêmes informations.");
        drag = new GestureDetector(getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (scale > 0) { cx += dx / scale; cy += dy / scale; invalidate(); }
                return true;
            }
            @Override public boolean onSingleTapUp(MotionEvent e) {
                for (float[] s : stops)
                    if (Math.hypot(s[1] - e.getX(), s[2] - e.getY()) < ui.dp(26)) {
                        performClick();
                        RouteMapView.this.open.accept(RouteMapView.this.book.entries.get((int) s[0] - 1));
                        return true;
                    }
                return false;
            }
        });
        pinch = new ScaleGestureDetector(getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) { zoom(d.getScaleFactor()); return true; }
        });
        return this;
    }

    void zoom(double factor) {
        scale = Math.max(ui.dp(1) * .25, Math.min(ui.dp(1) * 40, scale * factor));
        invalidate();
    }
    boolean toggleWhole() { whole = !whole; scale = 0; invalidate(); return whole; }
    void setCar(double[] position) {
        if (car == null && position != null && !whole && open != null) scale = 0; // recadrée sur la voiture
        car = position;
        invalidate();
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (drag == null) return super.onTouchEvent(e);
        pinch.onTouchEvent(e);
        drag.onTouchEvent(e); // onSingleTapUp appelle performClick
        return true;
    }

    private static double x(double lon) { return lon * KX; }
    private static double y(double lat) { return -lat * KY; }

    private void frame(float w, float h) {
        if (car != null && !whole) { cx = x(car[1]); cy = y(car[0]); scale = w / 45; return; }
        double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
        if (whole) for (double[] p : ROUTE) { x0 = Math.min(x0, x(p[1])); x1 = Math.max(x1, x(p[1])); y0 = Math.min(y0, y(p[0])); y1 = Math.max(y1, y(p[0])); }
        else {
            // Quelques arrêts autour du récit en cours, ou du départ.
            int from = Math.max(0, Math.min(book.entries.size() - 5, focus - 3));
            for (StoryBook.Entry e : book.entries.subList(from, from + 5)) {
                x0 = Math.min(x0, x(e.poi.lon)); x1 = Math.max(x1, x(e.poi.lon)); y0 = Math.min(y0, y(e.poi.lat)); y1 = Math.max(y1, y(e.poi.lat));
            }
        }
        cx = (x0 + x1) / 2; cy = (y0 + y1) / 2;
        int margin = ui.dp(whole ? 28 : 54);
        scale = Math.max(ui.dp(1) * .25, Math.min((w - 2 * margin) / (x1 - x0), (h - 2 * margin) / (y1 - y0)));
    }

    @Override protected void onDraw(Canvas g) {
        float w = getWidth() - coveredRight, h = getHeight() - coveredBottom;
        if (w <= 0 || h <= 0) return;
        if (scale <= 0) frame(w, h);
        double left = w / 2 - cx * scale, top = h / 2 - cy * scale;
        if (open != null) top += ui.dp(18); // place des boutons du haut

        Path road = new Path();
        List<float[]> along = new ArrayList<>();
        float px = 0, py = 0, step = ui.dp(4);
        for (int i = 0; i < ROUTE.length; i++) {
            float x = (float) (left + x(ROUTE[i][1]) * scale), y = (float) (top + y(ROUTE[i][0]) * scale);
            if (i == 0) road.moveTo(x, y); else road.lineTo(x, y);
            if (i > 0 && Math.max(px, x) > 0 && Math.min(px, x) < w && Math.max(py, y) > 0 && Math.min(py, y) < h) {
                int n = (int) Math.min(400, Math.ceil(Math.hypot(x - px, y - py) / step));
                for (int k = 0; k <= n; k++) along.add(new float[]{px + (x - px) * k / Math.max(1, n), py + (y - py) * k / Math.max(1, n)});
            }
            px = x; py = y;
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(ui.dp(5));
        paint.setColor(ui.amber);
        g.drawPath(road, paint);

        List<RectF> taken = new ArrayList<>();
        if (car != null) {
            float x = (float) (left + x(car[1]) * scale), y = (float) (top + y(car[0]) * scale);
            paint.setStyle(Paint.Style.FILL); paint.setColor(0xFFF8FAFC); g.drawCircle(x, y, ui.dp(11), paint);
            paint.setColor(0xFF1D4ED8); g.drawCircle(x, y, ui.dp(8), paint);
            taken.add(new RectF(x - ui.dp(12), y - ui.dp(12), x + ui.dp(12), y + ui.dp(12)));
        }

        // Le récit en cours d'abord ; un arrêt qui en chevauche un autre attend le zoom.
        stops.clear();
        if (focus > 0) stop(book.entries.get(focus - 1), left, top, w, h);
        for (StoryBook.Entry e : book.entries) if (e.number != focus) stop(e, left, top, w, h);
        paint.setTextAlign(Paint.Align.CENTER);
        for (float[] s : stops) {
            StoryBook.Entry e = book.entries.get((int) s[0] - 1);
            boolean now = e.number == focus, told = StoryBook.told(getContext(), e);
            float r = ui.dp(now ? 17 : 14);
            taken.add(new RectF(s[1] - r, s[2] - r, s[1] + r, s[2] + r));
            paint.setStyle(Paint.Style.FILL); paint.setColor(now ? ui.amber : told ? ui.green : ui.surface); g.drawCircle(s[1], s[2], r, paint);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(ui.dp(2.5f)); paint.setColor(now ? ui.text : told ? 0xFFF8FAFC : ui.amber); g.drawCircle(s[1], s[2], r, paint);
            paint.setStyle(Paint.Style.FILL); paint.setTypeface(ui.bold); paint.setTextSize(ui.dp(14)); paint.setColor(now ? ui.onAmber : told ? 0xFFF8FAFC : ui.text);
            g.drawText(String.valueOf(e.number), s[1], s[2] + ui.dp(5), paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setColor(ui.text);
        for (float[] s : stops) name(g, book.entries.get((int) s[0] - 1).name, s[1], s[2], w, h, taken, along);
    }

    private void stop(StoryBook.Entry e, double left, double top, float w, float h) {
        float x = (float) (left + x(e.poi.lon) * scale), y = (float) (top + y(e.poi.lat) * scale), m = ui.dp(17);
        if (x < m || y < m || x > w - m || y > h - m) return;
        for (float[] s : stops) if (Math.hypot(s[1] - x, s[2] - y) < ui.dp(33)) return;
        stops.add(new float[]{e.number, x, y});
    }

    /** Écrit le nom à la première place libre : jamais sur la route, un arrêt ou un autre nom. */
    private void name(Canvas g, String name, float x, float y, float w, float h, List<RectF> taken, List<float[]> along) {
        float t = paint.measureText(name), side = ui.dp(21), up = ui.dp(27), in = ui.dp(16), pad = ui.dp(3), half = ui.dp(10);
        float[][] places = {{x + side, y}, {x - side - t, y}, {x - t / 2, y + up}, {x - t / 2, y - up}, {x - in, y + up}, {x - in, y - up}, {x + in - t, y + up}, {x + in - t, y - up}};
        next:
        for (float[] p : places) {
            RectF r = new RectF(p[0] - pad, p[1] - half, p[0] + t + pad, p[1] + half);
            if (r.left < pad || r.right > w - pad || r.top < 0 || r.bottom > h) continue;
            for (RectF o : taken) if (RectF.intersects(o, r)) continue next;
            for (float[] a : along) if (r.contains(a[0], a[1])) continue next;
            taken.add(r);
            g.drawText(name, p[0], p[1] + ui.dp(5), paint);
            return;
        }
    }

    /** Fine ligne du trajet pour l'accueil, départ à gauche. */
    static final class Line extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Ui ui;
        Line(Ui ui) { super(ui.c); this.ui = ui; setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        @Override protected void onDraw(Canvas g) {
            double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
            for (double[] p : ROUTE) { x0 = Math.min(x0, p[1]); x1 = Math.max(x1, p[1]); y0 = Math.min(y0, p[0]); y1 = Math.max(y1, p[0]); }
            float m = ui.dp(10), w = getWidth() - 2 * m, h = getHeight() - 2 * m;
            Path path = new Path();
            float sx = 0, sy = 0, x = 0, y = 0;
            for (int i = 0; i < ROUTE.length; i++) {
                x = (float) (m + (x1 - ROUTE[i][1]) / (x1 - x0) * w); y = (float) (m + (y1 - ROUTE[i][0]) / (y1 - y0) * h);
                if (i == 0) { path.moveTo(x, y); sx = x; sy = y; } else path.lineTo(x, y);
            }
            paint.setColor(ui.amber);
            paint.setStyle(Paint.Style.STROKE); paint.setStrokeWidth(ui.dp(4)); paint.setStrokeJoin(Paint.Join.ROUND);
            g.drawPath(path, paint);
            paint.setStyle(Paint.Style.FILL);
            g.drawCircle(sx, sy, ui.dp(7), paint);
            g.drawCircle(x, y, ui.dp(7), paint);
        }
    }
}
