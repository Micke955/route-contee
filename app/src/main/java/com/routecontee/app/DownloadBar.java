package com.routecontee.app;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Fine barre au-dessus du menu, visible seulement pendant un téléchargement. */
final class DownloadBar extends LinearLayout {
    private static final long PERIOD = 700;
    private final TextView label, detail;
    private final Line line;
    private boolean quiet, full;
    private final Runnable poll = new Runnable() { public void run() { refresh(); postDelayed(this, PERIOD); } };

    DownloadBar(Ui ui) {
        super(ui.c);
        setOrientation(VERTICAL);
        setBackgroundColor(ui.surface);
        LinearLayout words = ui.row();
        words.setGravity(Gravity.CENTER_VERTICAL);
        words.setPadding(ui.dp(14), ui.dp(4), ui.dp(14), ui.dp(4));
        label = ui.note("", 11);
        detail = ui.note("", 11);
        for (TextView t : new TextView[]{label, detail}) t.setSingleLine();
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        words.addView(label, ui.box(0, -2, 1, 0, 0, 8, 0));
        words.addView(detail);
        addView(words, ui.box(-1, -2, 0, 0, 0, 0, 0));
        line = new Line(ui);
        addView(line, ui.box(-1, 3, 0, 0, 0, 0, 0));
        setVisibility(GONE);
        refresh();
    }
    /** Rien de superflu en roulant : cachée sur l'écran de conduite. */
    void quiet(boolean on) { quiet = on; refresh(); }

    private void refresh() {
        Downloads.Step s = quiet ? null : Downloads.current(getContext());
        if (s == null) {
            // Laisser voir la barre pleine un instant avant de la retirer.
            if (!quiet && getVisibility() == VISIBLE && !full && line.goal > .9f) { full = true; line.go(1); return; }
            setVisibility(GONE);
            line.reset();
            full = false;
            return;
        }
        full = false;
        Ui.put(label, s.label);
        Ui.put(detail, s.detail);
        line.go(s.part);
        setVisibility(VISIBLE);
    }
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); removeCallbacks(poll); poll.run(); }
    @Override protected void onDetachedFromWindow() { removeCallbacks(poll); super.onDetachedFromWindow(); }

    private static final class Line extends View {
        private final Paint paint = new Paint();
        private final int track, fill;
        private float shown = -1, goal;
        Line(Ui ui) { super(ui.c); track = ui.line; fill = ui.amber; setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO); }
        void reset() { shown = -1; goal = 0; }
        void go(float part) { goal = part; if (shown < 0 || part < shown) shown = part; invalidate(); }
        @Override protected void onDraw(Canvas c) {
            paint.setColor(track);
            c.drawRect(0, 0, getWidth(), getHeight(), paint);
            if (Math.abs(goal - shown) > .002f) { shown += (goal - shown) * .12f; postInvalidateOnAnimation(); } else shown = goal;
            paint.setColor(fill);
            c.drawRect(0, 0, getWidth() * Math.max(0, shown), getHeight(), paint);
        }
    }
}
