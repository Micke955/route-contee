package com.routecontee.app;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Style « Horizon Automobile » : couleurs sombre / plein soleil, polices et composants communs. */
final class Ui {
    final Context c;
    final boolean sun, landscape;
    final int back, surface, line, amber, green, text, muted, onAmber, heard;
    final Typeface title, body, bold;
    private final float density;

    static boolean sun(Context c) { return c.getSharedPreferences("tour-options", 0).getBoolean("soleil", false); }

    /** À appeler avant super.onCreate(). */
    static void theme(Activity a) { a.setTheme(sun(a) ? R.style.RouteContee_Soleil : R.style.RouteContee); }

    Ui(Context c) {
        this.c = c;
        sun = sun(c);
        landscape = c.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        density = c.getResources().getDisplayMetrics().density;
        back = Color.parseColor(sun ? "#F8FAFC" : "#0A101D");
        surface = Color.parseColor(sun ? "#FFFFFF" : "#131C31");
        line = Color.parseColor(sun ? "#CBD5E1" : "#23304C");
        amber = Color.parseColor(sun ? "#D97706" : "#FBBF24");
        green = Color.parseColor(sun ? "#1B4332" : "#2D6A4F");
        text = Color.parseColor(sun ? "#0F172A" : "#F8FAFC");
        muted = Color.parseColor(sun ? "#475569" : "#B8C6D9");
        onAmber = Color.parseColor(sun ? "#0F172A" : "#0A101D");
        heard = Color.parseColor(sun ? "#1B4332" : "#7FCBA4");
        title = c.getResources().getFont(R.font.barlow_condensed);
        body = c.getResources().getFont(R.font.jakarta_medium);
        bold = c.getResources().getFont(R.font.jakarta_bold);
    }

    int dp(float v) { return Math.round(v * density); }

    LinearLayout column() { LinearLayout l = new LinearLayout(c); l.setOrientation(LinearLayout.VERTICAL); return l; }
    LinearLayout row() { LinearLayout l = new LinearLayout(c); l.setGravity(Gravity.CENTER_VERTICAL); l.setBaselineAligned(false); return l; }

    /** Largeur et hauteur en dp ; -1 et -2 gardent leur sens Android. */
    LinearLayout.LayoutParams box(float w, float h, float weight, int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w < 0 ? (int) w : dp(w), h < 0 ? (int) h : dp(h), weight);
        p.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return p;
    }
    LinearLayout.LayoutParams wide(int top) { return box(-1, -2, 0, 0, top, 0, 0); }

    private TextView text(String s, float sp, int color, Typeface face) {
        TextView t = face == title ? new Title(c, sp) : new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(face);
        if (face != title) t.setFontFeatureSettings("tnum");
        return t;
    }
    TextView text(String s, float sp) { return text(s, sp, text, body); }
    TextView strong(String s, float sp) { return text(s, sp, text, bold); }
    TextView note(String s, float sp) { return text(s, sp, muted, body); }
    TextView heading(String s, float sp) {
        TextView t = text(s, sp, text, title);
        t.setLineSpacing(0, 1.08f);
        if (android.os.Build.VERSION.SDK_INT >= 28) t.setAccessibilityHeading(true);
        return t;
    }

    /** Titre qui rétrécit plutôt que de couper un mot ou de déborder de sa case. */
    static final class Title extends TextView {
        private final float most;
        private float size;
        Title(Context c, float sp) { super(c); most = size = sp; }
        @Override protected void onMeasure(int w, int h) {
            int width = View.MeasureSpec.getSize(w) - getPaddingLeft() - getPaddingRight();
            if (View.MeasureSpec.getMode(w) != View.MeasureSpec.UNSPECIFIED && width > 0) {
                float best = fit(width, View.MeasureSpec.getMode(h) == View.MeasureSpec.EXACTLY ? View.MeasureSpec.getSize(h) : Integer.MAX_VALUE);
                if (best != size) setTextSize(size = best); // seulement si elle change : sinon l'écran se redessinerait sans fin
            }
            super.onMeasure(w, h);
        }
        /** Essais faits à part, sans toucher au texte affiché. */
        private float fit(int width, int height) {
            android.text.TextPaint p = new android.text.TextPaint(getPaint());
            float unit = getResources().getDisplayMetrics().scaledDensity;
            for (float sp = most; sp > 20; sp--) {
                p.setTextSize(sp * unit);
                float longest = 0;
                for (String word : getText().toString().split("\\s+")) longest = Math.max(longest, p.measureText(word));
                if (longest <= width && android.text.StaticLayout.Builder.obtain(getText(), 0, getText().length(), p, width)
                        .setLineSpacing(0, getLineSpacingMultiplier()).setIncludePad(true).build().getHeight() <= height) return sp;
            }
            return 20;
        }
    }

    /** Barres du système de la couleur de l'écran. */
    void bars(Activity a, int bottom) {
        a.getWindow().setNavigationBarColor(bottom);
        if (sun) a.getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
    }

    static boolean hasPhoto(String name) { return photoOf(name) != 0; }
    private static int photoOf(String name) {
        return "Morillon".equals(name) ? R.drawable.photo_morillon : "La roche de Solutré".equals(name) ? R.drawable.photo_solutre
                : "Cluny".equals(name) ? R.drawable.photo_cluny : 0;
    }
    /** Ne change que si besoin : évite de réveiller le lecteur d'écran à chaque passage. */
    static void put(TextView v, String s) { if (!s.contentEquals(v.getText())) v.setText(s); }

    GradientDrawable shape(int fill, int radius, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(dp(2), stroke);
        return g;
    }
    Drawable press(Drawable content, int radius) {
        return new RippleDrawable(ColorStateList.valueOf(sun ? 0x33000000 : 0x40FFFFFF), content, shape(Color.WHITE, radius, 0));
    }

    private Button button(String label, float sp, int height, int color) {
        Button b = new Button(c);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(sp);
        b.setTypeface(bold);
        b.setTextColor(color);
        b.setMinHeight(dp(height));
        b.setMinimumHeight(dp(height));
        b.setStateListAnimator(null);
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        return b;
    }
    Button primary(String label) {
        Button b = button(label, 16, 64, onAmber);
        b.setBackground(press(shape(amber, 18, 0), 18));
        return b;
    }
    Button secondary(String label) {
        Button b = button(label, 14, 56, text);
        b.setBackground(press(shape(surface, 18, line), 18));
        return b;
    }
    /** Bouton discret, sans cadre. */
    Button quiet(String label) {
        Button b = button(label, 12, 48, muted);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setBackground(press(null, 12));
        return b;
    }
    void enable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(1f); // conserver le contraste, même pour une commande indisponible
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child instanceof TextView && !on) ((TextView) child).setTextColor(sun ? 0xFF334155 : muted);
            }
        }
    }

    ImageView illustration(int cell, int radius) {
        ImageView v = new ImageView(c);
        v.setImageDrawable(new Illustration(c, cell));
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        v.setBackground(shape(back, radius, 0));
        v.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        v.setClipToOutline(true);
        return v;
    }

    ImageView icon(int id, int size, int tint) {
        ImageView v = new ImageView(c);
        v.setImageResource(id);
        if (tint != 0) v.setColorFilter(tint, PorterDuff.Mode.SRC_IN);
        v.setLayoutParams(box(size, size, 0, 0, 0, 0, 0));
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    /** Photo du lieu, ou horizon dessiné quand il n'y en a pas. */
    ImageView photo(String name, int radius, boolean decorative) {
        Photo v = new Photo(c);
        v.show(this, name);
        if (decorative) v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        if (radius > 0) {
            v.setBackground(shape(surface, radius, 0));
            v.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
            v.setClipToOutline(true);
        }
        return v;
    }

    /** Remplit la place donnée ; ne réclame jamais la taille de l'image. */
    static final class Photo extends ImageView {
        Photo(Context c) { super(c); setScaleType(ScaleType.CENTER_CROP); }
        void show(Ui ui, String name) {
            int id = photoOf(name);
            if (id != 0) setImageResource(id); else setImageDrawable(new Illustration(ui.c, Illustration.forPlace(name)));
            setContentDescription(id == 0 ? null : name);
        }
        @Override protected void onMeasure(int w, int h) {
            setMeasuredDimension(getDefaultSize(getSuggestedMinimumWidth(), w), getDefaultSize(getSuggestedMinimumHeight(), h));
        }
    }

    /** Ciel, collines et route, dessinés. */
    static final class Horizon extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final int green, amber;
        Horizon(int green, int amber) { this.green = green; this.amber = amber; }
        @Override public void draw(Canvas g) {
            Rect b = getBounds();
            float w = b.width(), h = b.height();
            g.save();
            g.clipRect(b);
            g.translate(b.left, b.top);
            paint.setShader(new LinearGradient(0, 0, 0, h * .75f, 0xFF5B7FA6, 0xFFE8B778, Shader.TileMode.CLAMP));
            g.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
            paint.setColor(0xFF24543F);
            g.drawOval(w * .35f, h * .5f, w * 1.6f, h * 1.9f, paint);
            paint.setColor(green);
            g.drawOval(-w * .6f, h * .42f, w * 1.05f, h * 1.9f, paint);
            Path road = new Path();
            road.moveTo(w * .49f, h * .66f); road.lineTo(w * .52f, h * .66f); road.lineTo(w * .5f, h); road.lineTo(w * .43f, h); road.close();
            paint.setColor(amber);
            g.drawPath(road, paint);
            g.restore();
        }
        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(android.graphics.ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    SeekBar seekBar() {
        SeekBar s = new SeekBar(c);
        s.setMinimumHeight(dp(48));
        s.setSplitTrack(false);
        LayerDrawable track = new LayerDrawable(new Drawable[]{shape(line, 5, 0), new ClipDrawable(shape(amber, 5, 0), Gravity.START, ClipDrawable.HORIZONTAL)});
        track.setId(0, android.R.id.background);
        track.setId(1, android.R.id.progress);
        for (int i = 0; i < 2; i++) { track.setLayerHeight(i, dp(10)); track.setLayerGravity(i, Gravity.CENTER_VERTICAL | Gravity.FILL_HORIZONTAL); }
        s.setProgressDrawable(track);
        GradientDrawable thumb = shape(amber, 13, back);
        thumb.setStroke(dp(4), back);
        thumb.setSize(dp(28), dp(28));
        s.setThumb(thumb);
        s.setPadding(dp(14), 0, dp(14), 0);
        s.setContentDescription("Avancement du récit");
        return s;
    }

    /** Écrans secondaires (trajet à préparer, voix Qwen) : mêmes couleurs, mêmes boutons. */
    LinearLayout page(Activity a) {
        bars(a, back);
        LinearLayout page = column();
        page.setPadding(dp(20), dp(20), dp(20), dp(28));
        android.widget.ScrollView scroll = new android.widget.ScrollView(c);
        scroll.setBackground(new ColorDrawable(back));
        scroll.addView(page);
        LinearLayout root = column();
        root.setBackgroundColor(back);
        Button backButton = quiet("‹ Retour");
        backButton.setOnClickListener(v -> a.finish());
        root.addView(backButton, box(-2, 48, 0, 12, 0, 0, 0));
        root.addView(scroll, box(-1, 0, 1, 0, 0, 0, 0));
        root.addView(new DownloadBar(this), box(-1, -2, 0, 0, 0, 0, 0));
        a.setContentView(root);
        return page;
    }
    TextView label(LinearLayout page, String s, int size) {
        TextView v = size >= 24 ? heading(s, size + 4) : size >= 17 ? text(s, size) : note(s, size);
        page.addView(v, wide(12));
        return v;
    }
    Button action(LinearLayout page, String s) { Button b = secondary(s); page.addView(b, wide(12)); return b; }
}
