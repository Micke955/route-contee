package com.routecontee.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Tous les écrans de la visite : accueil, trajet, conduite, fiche d'un récit et réglages.
 * En roulant, l'écran ne montre que le lieu, où regarder et trois gros boutons.
 */
public class MainActivity extends Activity {

    private static final int REQ_LOCATION = 1;
    private static final int REQ_NOTIF_SIM = 2;
    private static final String READY = "Prêt.";

    private enum Screen { ACCUEIL, EXPLORER, TRAJET, CONDUITE, FICHE, REGLAGES }

    private Ui ui;
    private StoryBook book;
    private FrameLayout content;
    private LinearLayout nav;
    private Screen screen = Screen.ACCUEIL;
    private Screen before = Screen.TRAJET;
    private int sheet = 1;      // récit ouvert dans la fiche
    private String shown = "";  // état dessiné : l'écran n'est reconstruit que s'il change
    private boolean wasRunning;
    private boolean receiverRegistered = false;

    // Vues mises à jour sans reconstruire l'écran ; nulles quand l'écran ne les a pas.
    private TextView statusView, whereView, noteView, elapsed, total, nextView, countView, tripSummary;
    private final Countdown countdown = new Countdown();
    private ImageView arrow, pauseIcon;
    private TextView pauseLabel;
    private Button pauseButton, startButton, simButton, voiceButton, locationButton, tripButton, listenButton;
    private View replayButton, skipButton, progressBox;
    private SeekBar seek;
    private boolean seeking;
    private RouteMapView map;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable slow = new Runnable() { public void run() { refresh(); handler.postDelayed(this, 2000); } };
    private final Runnable fast = new Runnable() { public void run() { tick(); handler.postDelayed(this, 500); } };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refresh();
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        Ui.theme(this);
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        ui = new Ui(this);
        book = StoryBook.get(this);
        wasRunning = TourService.running;
        if (state != null) {
            screen = Screen.valueOf(state.getString("screen", Screen.ACCUEIL.name()));
            before = Screen.valueOf(state.getString("before", Screen.TRAJET.name()));
            sheet = state.getInt("sheet", 1);
        } else if (TourService.running && !TourService.single) screen = Screen.CONDUITE;

        LinearLayout root = ui.landscape ? new LinearLayout(this) : ui.column();
        root.setBackgroundColor(ui.back);
        content = new FrameLayout(this);
        nav = ui.landscape ? ui.column() : new LinearLayout(this);
        nav.setBackgroundColor(ui.surface);
        if (ui.landscape) {
            root.addView(nav, ui.box(76, -1, 0, 0, 0, 0, 0));
            root.addView(content, ui.box(0, -1, 1, 0, 0, 0, 0));
        } else {
            root.addView(content, ui.box(-1, 0, 1, 0, 0, 0, 0));
            root.addView(nav, ui.box(-1, 76, 0, 0, 0, 0, 0));
        }
        setContentView(root);
        String requested = getIntent().getStringExtra("screen");
        if (state == null && requested != null) {
            try { screen = Screen.valueOf(requested); } catch (IllegalArgumentException ignored) { }
        }
        show(screen);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String requested = intent.getStringExtra("screen");
        if (requested != null) try { show(Screen.valueOf(requested)); } catch (IllegalArgumentException ignored) { }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("screen", screen.name());
        out.putString("before", before.name());
        out.putInt("sheet", sheet);
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(TourService.ACTION_UPDATE);
        // Méthode à drapeaux disponible dès Android 8 (minSdk 26) ; le drapeau est ignoré avant Android 13.
        registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
        receiverRegistered = true;
        handler.post(slow);
        handler.post(fast);
    }

    @Override
    protected void onPause() {
        handler.removeCallbacks(slow);
        handler.removeCallbacks(fast);
        if (receiverRegistered) {
            unregisterReceiver(receiver);
            receiverRegistered = false;
        }
        super.onPause();
    }

    @SuppressLint("GestureBackNavigation") // toujours appelé avec targetSdk 34
    @Override
    public void onBackPressed() {
        if (screen == Screen.ACCUEIL) super.onBackPressed();
        else show(screen == Screen.FICHE ? before : Screen.ACCUEIL);
    }

    // ---------- navigation ----------

    private void show(Screen next) {
        // Un récit écouté seul s'arrête quand on quitte sa fiche.
        if (next != Screen.FICHE && TourService.single) stopService(new Intent(this, TourService.class));
        if (next == Screen.FICHE && screen != Screen.FICHE) before = screen;
        screen = next;
        draw();
        refresh();
    }

    private void open(StoryBook.Entry e) {
        sheet = e.number;
        show(Screen.FICHE);
    }

    private String wanted() {
        if (screen != Screen.CONDUITE) return screen.name() + sheet;
        if (!TourService.running || TourService.single) return "arret";
        NarrationLogic.Poi p = TourService.story();
        if (p != null) return "recit" + p.id;
        p = TourService.nextStory();
        return "entre" + (p == null ? "" : p.id) + TourService.locationOff + TourService.voiceMissing;
    }

    private void draw() {
        shown = wanted();
        statusView = whereView = noteView = elapsed = total = nextView = countView = tripSummary = pauseLabel = null;
        arrow = pauseIcon = null;
        pauseButton = startButton = simButton = voiceButton = locationButton = tripButton = listenButton = null;
        replayButton = skipButton = progressBox = null;
        seek = null; seeking = false; map = null;
        content.removeAllViews();
        View view;
        switch (screen) {
            case TRAJET: view = trip(); break;
            case CONDUITE: view = shown.startsWith("recit") ? drive(TourService.story()) : shown.startsWith("entre") ? between() : parked(); break;
            case FICHE: view = sheet(book.entries.get(sheet - 1)); break;
            case REGLAGES: view = settings(); break;
            default: view = home();
        }
        content.addView(view, new FrameLayout.LayoutParams(-1, -1));
        drawNav();
    }

    private void drawNav() {
        boolean driving = shown.startsWith("recit") || shown.startsWith("entre");
        nav.setVisibility(driving ? View.GONE : View.VISIBLE); // rien de superflu en roulant
        ui.bars(this, driving ? ui.back : ui.surface);
        nav.removeAllViews();
        navItem("Accueil", R.drawable.nav_accueil, Screen.ACCUEIL);
        navItem("Explorer", R.drawable.rc_explorer, Screen.EXPLORER);
        navItem("Trajet", R.drawable.nav_trajet, Screen.TRAJET);
        navItem("Réglages", R.drawable.nav_reglages, Screen.REGLAGES);
    }

    private void navItem(String label, int icon, Screen target) {
        boolean on = screen == target || (screen == Screen.FICHE && target == Screen.TRAJET);
        LinearLayout item = ui.column();
        item.setGravity(Gravity.CENTER);
        item.addView(ui.icon(icon, 26, on ? ui.amber : ui.muted));
        TextView t = on ? ui.strong(label, 11) : ui.note(label, 11);
        t.setPadding(0, ui.dp(4), 0, 0);
        item.addView(t, ui.box(-2, -2, 0, 0, 0, 0, 0));
        item.setBackground(ui.press(null, 14));
        item.setSelected(on);
        item.setFocusable(true);
        item.setOnClickListener(v -> { if (target == Screen.EXPLORER) explore(""); else show(target); });
        nav.addView(item, ui.landscape ? ui.box(-1, 0, 1, 0, 0, 0, 0) : ui.box(0, -1, 1, 0, 0, 0, 0));
    }

    // ---------- 1. accueil ----------

    private void explore(String department) {
        startActivity(new Intent(this, LibraryActivity.class).putExtra("department", department));
    }

    private View home() {
        LinearLayout page = ui.column();
        page.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(24));
        LinearLayout brand = ui.row();
        brand.addView(ui.icon(R.drawable.logo, 40, 0));
        LinearLayout wordmark = ui.column();
        wordmark.addView(ui.heading("Route Contée", 28));
        wordmark.addView(ui.note("HORIZON AUTOMOBILE", 10));
        brand.addView(wordmark, ui.box(0, -2, 1, 10, 0, 0, 0));
        page.addView(brand);

        LinearLayout intro = ui.column();
        LinearLayout hero = ui.row();
        LinearLayout copy = ui.column();
        copy.addView(ui.note("VOTRE COMPAGNON DE ROUTE", 11));
        copy.addView(ui.heading("Installez-vous.\nOn vous raconte.", ui.landscape ? 30 : 32), ui.wide(8));
        hero.addView(copy, ui.box(0, -2, 1.15f, 0, 0, 8, 0));
        hero.addView(ui.illustration(0, 22), ui.box(0, ui.landscape ? 140 : 166, .85f, 0, 0, 0, 0));
        intro.addView(hero, ui.wide(16));
        startButton = ui.primary("");
        startButton.setOnClickListener(v -> { if (TourService.running) show(Screen.CONDUITE); else startRealTour(); });
        simButton = ui.secondary("");
        simButton.setOnClickListener(v -> { if (TourService.running) confirmStop(); else startSimulation(); });
        intro.addView(startButton, ui.wide(12));
        intro.addView(simButton, ui.wide(8));
        intro.addView(ui.note("96 départements à explorer.\nDes récits gratuits, à emporter sans réseau.", 13), ui.wide(12));
        statusView = ui.strong("", 14);
        intro.addView(statusView, ui.wide(6));
        problems(intro);

        LinearLayout discovery = ui.column();
        LinearLayout heading = ui.row();
        heading.addView(ui.heading("Explorer la France", 26), ui.box(0, -2, 1, 0, 0, 0, 0));
        Button all = ui.quiet("Tout voir");
        all.setTextColor(ui.sun ? 0xFF7C4200 : ui.amber);
        all.setOnClickListener(v -> explore(""));
        heading.addView(all);
        discovery.addView(heading, ui.wide(12));
        LinearLayout departments = new LinearLayout(this);
        String[] codes = {"18", "74", "85"}, names = {"Cher", "Haute-Savoie", "Vendée"};
        for (int i = 0; i < codes.length; i++) {
            final String code = codes[i];
            LinearLayout card = ui.column();
            card.setMinimumHeight(ui.dp(48));
            card.addView(ui.illustration(Illustration.forDepartment(code), 18), ui.box(-1, ui.landscape ? 84 : 96, 0, 0, 0, 0, 0));
            card.addView(ui.heading(names[i], 20), ui.wide(6));
            card.addView(ui.note("Découvrir", 11), ui.wide(2));
            card.setBackground(ui.press(null, 18));
            card.setFocusable(true);
            card.setContentDescription("Explorer " + names[i]);
            card.setOnClickListener(v -> explore(code));
            departments.addView(card, ui.box(0, -2, 1, i == 0 ? 0 : 8, 0, 0, 0));
        }
        discovery.addView(departments, ui.wide(10));
        Button prepare = ui.secondary("Préparer mon trajet");
        prepare.setBackground(ui.press(ui.shape(0xFF1B4332, 16, 0), 16));
        prepare.setTextColor(0xFFF8FAFC);
        prepare.setOnClickListener(v -> startActivity(new Intent(this, TripActivity.class)));
        discovery.addView(prepare, ui.wide(16));
        tripSummary = ui.note("", 13);
        discovery.addView(tripSummary, ui.wide(8));
        if (ui.landscape) {
            LinearLayout halves = new LinearLayout(this);
            halves.addView(intro, ui.box(0, -2, 1.15f, 0, 0, 20, 0));
            halves.addView(discovery, ui.box(0, -2, 1, 0, 0, 0, 0));
            page.addView(halves);
        } else { page.addView(intro); page.addView(discovery); }
        return scroll(page);
    }

    /** Boutons d'aide, visibles seulement quand il manque quelque chose. */
    private void problems(LinearLayout page) {
        voiceButton = ui.secondary("Installer la voix française");
        voiceButton.setOnClickListener(v -> openVoiceInstall());
        page.addView(voiceButton, ui.wide(8));
        locationButton = ui.secondary("Activer la localisation du téléphone");
        locationButton.setOnClickListener(v -> openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
        page.addView(locationButton, ui.wide(8));
    }

    private ScrollView scroll(View page) {
        ScrollView s = new ScrollView(this);
        s.setFillViewport(true);
        s.addView(page);
        return s;
    }

    // ---------- 2. trajet ----------

    private int current() {
        NarrationLogic.Poi p = TourService.story();
        if (p == null || p.id == Jokes.ID) p = TourService.nextStory();
        StoryBook.Entry e = p == null ? null : book.find(p.id);
        return e == null ? 0 : e.number;
    }

    @SuppressLint("ClickableViewAccessibility") // la poignée s'ouvre aussi d'un simple appui
    private View trip() {
        FrameLayout page = new FrameLayout(this);
        int now = current();
        map = new RouteMapView(ui, book).interactive(now, this::open);
        map.setCar(TourService.car());
        page.addView(map, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout panel = ui.column();
        int panelWidth = ui.dp(380);
        LinearLayout handle = ui.column();
        handle.setPadding(ui.dp(20), ui.dp(10), ui.dp(20), ui.dp(8));
        LinearLayout titles = ui.row();
        titles.addView(ui.heading(book.entries.size() + " récits", 26), ui.box(0, -2, 1, 0, 0, 0, 0));
        int told = 0;
        for (StoryBook.Entry e : book.entries) if (StoryBook.told(this, e)) told++;
        titles.addView(ui.note(told == 0 ? "aucun écouté" : told == 1 ? "1 écouté" : told + " écoutés", 14));
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setPadding(ui.dp(8), 0, ui.dp(8), ui.dp(8));
        list.setClipToPadding(false);
        list.setAdapter(new Stories(now));
        list.setOnItemClickListener((l, v, at, id) -> open(book.entries.get(at)));
        if (now > 2) list.setSelection(now - 2);

        if (ui.landscape) {
            map.coveredRight = panelWidth;
            handle.addView(titles, ui.wide(6));
            panel.setBackgroundColor(ui.surface);
            page.addView(panel, new FrameLayout.LayoutParams(panelWidth, -1, Gravity.END));
        } else {
            View grip = new View(this);
            grip.setBackground(ui.shape(ui.muted, 3, 0));
            LinearLayout.LayoutParams g = ui.box(44, 5, 0, 0, 0, 0, 0);
            g.gravity = Gravity.CENTER_HORIZONTAL;
            handle.addView(grip, g);
            handle.addView(titles, ui.wide(8));
            android.graphics.drawable.GradientDrawable top = ui.shape(ui.surface, 0, 0);
            float r = ui.dp(24);
            top.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
            panel.setBackground(top);
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, ui.dp(340), Gravity.BOTTOM);
            map.coveredBottom = p.height;
            page.addView(panel, p);
            handle.setFocusable(true);
            handle.setContentDescription("Liste des récits : agrandir ou réduire");
            handle.setOnClickListener(v -> slide(page, panel, p.height > page.getHeight() * .65f ? 1 : 2));
            float[] start = new float[3]; // position du doigt, hauteur, glissé
            handle.setOnTouchListener((v, e) -> {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN: start[0] = e.getRawY(); start[1] = p.height; start[2] = 0; return true;
                    case MotionEvent.ACTION_MOVE:
                        float d = start[0] - e.getRawY();
                        if (Math.abs(d) > ui.dp(6)) start[2] = 1;
                        if (start[2] == 1) { p.height = (int) Math.max(snap(page, 0), Math.min(snap(page, 2), start[1] + d)); panel.setLayoutParams(p); }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (start[2] == 0) { v.performClick(); return true; }
                        int best = 0;
                        for (int i = 1; i < 3; i++) if (Math.abs(snap(page, i) - p.height) < Math.abs(snap(page, best) - p.height)) best = i;
                        slide(page, panel, best);
                        return true;
                    default: return true;
                }
            });
        }
        panel.addView(handle);
        panel.addView(list, ui.box(-1, 0, 1, 0, 0, 0, 0));

        Button whole = ui.secondary("Tout le trajet");
        whole.setTextSize(15);
        whole.setMinHeight(ui.dp(48));
        whole.setOnClickListener(v -> whole.setText(map.toggleWhole() ? "Vue rapprochée" : "Tout le trajet"));
        page.addView(whole, corner(-2, Gravity.START, 14, 0));
        Button plus = ui.secondary("+"), minus = ui.secondary("−");
        plus.setContentDescription("Agrandir la carte");
        minus.setContentDescription("Réduire la carte");
        plus.setOnClickListener(v -> map.zoom(1.7));
        minus.setOnClickListener(v -> map.zoom(1 / 1.7));
        int end = ui.landscape ? panelWidth : 0;
        page.addView(plus, corner(ui.dp(48), Gravity.END, 14, end));
        page.addView(minus, corner(ui.dp(48), Gravity.END, 70, end));
        return page;
    }

    private FrameLayout.LayoutParams corner(int width, int side, int top, int end) {
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(width, ui.dp(48), Gravity.TOP | side);
        p.setMargins(ui.dp(14), ui.dp(top), ui.dp(14) + end, 0);
        return p;
    }
    private int snap(View page, int step) { return step == 0 ? ui.dp(76) : Math.round(page.getHeight() * (step == 1 ? .5f : .85f)); }
    private void slide(View page, View panel, int step) {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) panel.getLayoutParams();
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofInt(p.height, snap(page, step));
        a.addUpdateListener(x -> { p.height = (int) x.getAnimatedValue(); panel.setLayoutParams(p); });
        a.setDuration(220).start();
        if (map != null && step < 2) { map.coveredBottom = snap(page, step); map.invalidate(); }
    }

    private final class Stories extends BaseAdapter {
        private final int now;
        Stories(int now) { this.now = now; }
        @Override public int getCount() { return book.entries.size(); }
        @Override public Object getItem(int at) { return book.entries.get(at); }
        @Override public long getItemId(int at) { return at; }
        @Override public View getView(int at, View old, ViewGroup parent) {
            LinearLayout row = (LinearLayout) old;
            if (row == null) {
                row = ui.row();
                row.setPadding(ui.dp(4), ui.dp(9), ui.dp(12), ui.dp(9));
                TextView number = ui.strong("", 15);
                number.setGravity(Gravity.END);
                row.addView(number, ui.box(28, -2, 0, 0, 0, 10, 0));
                row.addView(ui.photo("", 10, true), ui.box(66, 52, 0, 0, 0, 12, 0));
                LinearLayout middle = ui.column();
                middle.addView(ui.strong("", 16));
                middle.addView(ui.note("", 14));
                row.addView(middle, ui.box(0, -2, 1, 0, 0, 8, 0));
                row.addView(ui.strong("", 13));
            }
            StoryBook.Entry e = book.entries.get(at);
            boolean told = StoryBook.told(MainActivity.this, e);
            TextView number = (TextView) row.getChildAt(0), state = (TextView) row.getChildAt(3);
            number.setText(String.valueOf(e.number));
            number.setTextColor(ui.muted);
            ((Ui.Photo) row.getChildAt(1)).show(ui, e.name);
            LinearLayout middle = (LinearLayout) row.getChildAt(2);
            ((TextView) middle.getChildAt(0)).setText(e.name);
            ((TextView) middle.getChildAt(1)).setText(StoryBook.length(e.seconds));
            state.setText(told ? "Écouté" : "À écouter");
            state.setTextColor(told ? ui.heard : ui.muted);
            row.setBackground(e.number == now ? ui.shape(ui.back, 14, ui.amber) : null);
            return row;
        }
    }

    // ---------- 3. conduite ----------

    private LinearLayout driveTop() {
        LinearLayout top = ui.row();
        Button quit = ui.quiet("Quitter la visite");
        quit.setOnClickListener(v -> confirmStop());
        Button route = ui.quiet("Voir le trajet");
        route.setOnClickListener(v -> show(Screen.TRAJET));
        top.addView(quit);
        top.addView(new View(this), ui.box(0, 1, 1, 0, 0, 0, 0));
        top.addView(route);
        return top;
    }

    private View drive(NarrationLogic.Poi p) {
        StoryBook.Entry e = book.find(p.id);
        String name = e == null ? p.title.replaceAll("\\s*\\(.*\\)$", "") : e.name;
        LinearLayout look = directionBlock();
        TextView title = ui.heading(name, ui.landscape ? 34 : 44);
        title.setGravity(Gravity.CENTER);
        // Le nom entier reste accessible ; la vue adapte sa taille à l’espace, sans ellipses.
        title.setContentDescription(name);
        LinearLayout page = drivingPage();
        if (ui.landscape) {
            LinearLayout halves = new LinearLayout(this);
            halves.addView(look, ui.box(156, -1, 0, 0, 0, 16, 0));
            LinearLayout what = ui.column();
            what.addView(title, ui.box(-1, 0, 1, 0, 0, 0, 0));
            what.addView(progress(e), ui.box(-1, 62, 0, 0, 0, 0, 4));
            what.addView(drivingCommands(), ui.box(-1, 96, 0, 0, 0, 0, 0));
            halves.addView(what, ui.box(0, -1, 1, 0, 0, 0, 0));
            page.addView(halves, ui.box(-1, 0, 1, 0, 4, 0, 0));
        } else {
            LinearLayout center = ui.column();
            center.setGravity(Gravity.CENTER);
            center.addView(look, ui.box(-1, 0, .45f, 0, 0, 0, 8));
            center.addView(title, ui.box(-1, 0, .55f, 0, 0, 0, 0));
            page.addView(center, ui.box(-1, 0, 1, 0, 8, 0, 0));
            page.addView(progress(e), ui.box(-1, 62, 0, 0, 0, 0, 8));
            page.addView(drivingCommands(), ui.box(-1, 96, 0, 0, 0, 0, 0));
        }
        return page;
    }

    private LinearLayout drivingPage() {
        LinearLayout page = ui.column();
        page.setPadding(ui.dp(16), ui.dp(4), ui.dp(16), ui.dp(8));
        page.addView(driveTop(), ui.box(-1, 48, 0, 0, 0, 0, 0));
        return page;
    }

    private LinearLayout directionBlock() {
        LinearLayout look = ui.column();
        look.setGravity(Gravity.CENTER);
        arrow = ui.icon(R.drawable.rc_autour, 0, ui.sun ? ui.text : 0xFFFBBF24);
        look.addView(arrow, ui.box(ui.landscape ? 92 : 104, 0, 1, 0, 0, 0, 8));
        whereView = ui.strong("", ui.landscape ? 22 : 25);
        whereView.setTextColor(ui.sun ? ui.text : 0xFFFBBF24);
        whereView.setGravity(Gravity.CENTER);
        look.addView(whereView, ui.wide(0));
        return look;
    }

    private LinearLayout drivingCommands() {
        LinearLayout commands = ui.row();
        replayButton = command("Réécouter", R.drawable.ic_relire, false, TourService.ACTION_REPLAY);
        View pause = command("Pause", R.drawable.ic_pause, true, null);
        pauseIcon = (ImageView) ((LinearLayout) pause).getChildAt(0);
        pauseLabel = (TextView) ((LinearLayout) pause).getChildAt(1);
        skipButton = command("Passer", R.drawable.ic_passer, false, TourService.ACTION_SKIP);
        commands.addView(replayButton, ui.box(0, 96, 1, 0, 0, 8, 0));
        commands.addView(pause, ui.box(0, 96, 1, 0, 0, 8, 0));
        commands.addView(skipButton, ui.box(0, 96, 1, 0, 0, 0, 0));
        return commands;
    }

    private View command(String label, int icon, boolean main, String action) {
        LinearLayout b = ui.column();
        b.setGravity(Gravity.CENTER);
        b.addView(ui.icon(icon, 30, main ? ui.onAmber : ui.text));
        TextView t = ui.strong(label, 14);
        t.setTextColor(main ? ui.onAmber : ui.text);
        t.setMaxLines(1);
        t.setGravity(Gravity.CENTER);
        // Rétrécit si le téléphone est réglé sur un très gros texte.
        t.setAutoSizeTextTypeUniformWithConfiguration(12, 14, 1, android.util.TypedValue.COMPLEX_UNIT_SP);
        b.addView(t, ui.box(-1, 30, 0, 2, 4, 2, 0));
        b.setBackground(ui.press(main ? ui.shape(0xFFFBBF24, 20, 0) : ui.shape(ui.surface, 20, ui.line), 22));
        b.setFocusable(true);
        b.setOnClickListener(v -> command(action != null ? action : TourService.paused ? TourService.ACTION_RESUME : TourService.ACTION_PAUSE));
        return b;
    }

    private void command(String action) {
        if (TourService.running) startService(new Intent(this, TourService.class).setAction(action));
    }

    /** Barre d'avancement ; masquée quand la voix du téléphone ne donne pas de durée. */
    private View progress(StoryBook.Entry e) {
        LinearLayout box = ui.column();
        progressBox = box;
        seek = ui.seekBar();
        seek.setMax(e == null ? 0 : e.seconds * 1000);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onStartTrackingTouch(SeekBar s) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar s) { seeking = false; TourService.seek(s.getProgress()); }
            @Override public void onProgressChanged(SeekBar s, int at, boolean user) {
                if (!user) return;
                elapsed.setText(StoryBook.clock(at));
                if (!seeking) TourService.seek(at); // clavier ou lecteur d'écran
            }
        });
        box.addView(seek, ui.box(-1, 48, 0, 0, 0, 0, 0));
        LinearLayout times = ui.row();
        elapsed = ui.note("0:00", 11);
        noteView = ui.strong("", 11);
        noteView.setGravity(Gravity.CENTER);
        noteView.setMaxLines(1);
        total = ui.note("", 11);
        times.addView(elapsed);
        times.addView(noteView, ui.box(0, -2, 1, 8, 0, 8, 0));
        times.addView(total);
        times.setPadding(ui.dp(2), 0, ui.dp(2), 0);
        box.addView(times);
        if (screen == Screen.CONDUITE && ui.sun) {
            elapsed.setTextColor(0xFF334155); total.setTextColor(0xFF334155);
            noteView.setTextColor(0xFF334155);
        }
        return box;
    }

    // ---------- 4. entre deux récits ----------

    private View between() {
        LinearLayout page = drivingPage();
        boolean gps = TourService.locationOff;
        NarrationLogic.Poi upcoming = TourService.nextStory();
        LinearLayout symbol = ui.column(); symbol.setGravity(Gravity.CENTER);
        if (gps || upcoming == null) {
            ImageView mark = ui.icon(gps ? R.drawable.rc_gps_coupe : R.drawable.logo, 64, gps ? ui.text : 0);
            symbol.addView(mark, ui.box(64, 72, 0, 0, 0, 0, 8));
        } else {
            TextView upcomingLabel = ui.note("Prochain récit", 13); upcomingLabel.setGravity(Gravity.CENTER);
            symbol.addView(upcomingLabel, ui.wide(0));
        }
        countView = ui.heading("", ui.landscape ? 38 : 52);
        countView.setTextColor(ui.sun ? 0xFF7C4200 : ui.amber); countView.setGravity(Gravity.CENTER);
        symbol.addView(countView, ui.wide(6));
        nextView = ui.heading("", ui.landscape ? 32 : 38); nextView.setGravity(Gravity.CENTER);
        noteView = ui.note("", ui.landscape ? 12 : 14); noteView.setGravity(Gravity.CENTER);
        if (ui.sun) noteView.setTextColor(0xFF334155);
        if (ui.landscape) {
            LinearLayout halves = new LinearLayout(this);
            halves.addView(symbol, ui.box(156, -1, 0, 0, 0, 16, 0));
            LinearLayout right = ui.column(); right.setGravity(Gravity.CENTER);
            right.addView(nextView, ui.box(-1, 0, 1, 0, 0, 0, 0));
            right.addView(noteView, ui.wide(4));
            halves.addView(right, ui.box(0, -1, 1, 0, 0, 0, 0));
            page.addView(halves, ui.box(-1, 0, 1, 0, 8, 0, 12));
        } else {
            LinearLayout calm = ui.column(); calm.setGravity(Gravity.CENTER);
            calm.addView(symbol, ui.wide(0)); calm.addView(nextView, ui.wide(12)); calm.addView(noteView, ui.wide(12));
            page.addView(calm, ui.box(-1, 0, 1, 0, 8, 0, 12));
        }
        page.addView(drivingCommands(), ui.box(-1, 96, 0, 0, 0, 0, 0));
        return page;
    }

    private View parked() {
        LinearLayout page = ui.column();
        page.setGravity(Gravity.CENTER);
        page.setPadding(ui.dp(20), ui.dp(20), ui.dp(20), ui.dp(20));
        page.addView(ui.heading("Prêt à prendre la route ?", 40), ui.wide(0));
        page.addView(ui.text("Pendant la visite, cet écran montre le lieu raconté, de quel côté regarder et trois gros boutons. "
                + "Lancez-la avant de partir.", 17), ui.wide(12));
        Button go = ui.primary("Démarrer la visite");
        go.setOnClickListener(v -> startRealTour());
        page.addView(go, ui.wide(24));
        Button listen = ui.secondary("Écouter sans rouler");
        listen.setOnClickListener(v -> startSimulation());
        page.addView(listen, ui.wide(10));
        return scroll(page);
    }

    private void confirmStop() {
        new AlertDialog.Builder(this)
                .setTitle("Arrêter la visite ?")
                .setMessage("Les récits déjà écoutés restent mémorisés.")
                .setPositiveButton("Arrêter", (d, w) -> { stopService(new Intent(this, TourService.class)); show(Screen.ACCUEIL); })
                .setNegativeButton("Continuer", null)
                .show();
    }

    // ---------- 5. fiche d'un récit ----------

    private View sheet(StoryBook.Entry e) {
        LinearLayout body = ui.column();
        body.setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(26));
        body.addView(ui.heading(e.poi.title, 34), ui.wide(0));
        body.addView(ui.note("Récit " + e.number + " · " + StoryBook.length(e.seconds) + " · au kilomètre " + e.km, 15), ui.wide(8));
        listenButton = ui.primary("Écouter");
        listenButton.setOnClickListener(v -> listen(e));
        body.addView(listenButton, ui.wide(16));
        body.addView(progress(e), ui.wide(8));
        TextView text = ui.text(e.poi.text, 17);
        text.setLineSpacing(0, 1.35f);
        text.setTextIsSelectable(true);
        body.addView(text, ui.wide(16));
        body.addView(ui.heading("Position sur la carte", 24), ui.wide(20));
        RouteMapView mini = new RouteMapView(ui, book).around(e.number);
        mini.setBackground(ui.shape(ui.surface, 18, ui.line));
        body.addView(mini, ui.box(-1, 170, 0, 0, 10, 0, 0));
        if (ui.landscape) {
            LinearLayout page = new LinearLayout(this);
            page.addView(ui.photo(e.name, 0, false), ui.box(0, -1, 40, 0, 0, 0, 0));
            page.addView(scroll(body), ui.box(0, -1, 60, 0, 0, 0, 0));
            return page;
        }
        LinearLayout page = ui.column();
        page.addView(ui.photo(e.name, 0, false), ui.box(-1, 220, 0, 0, 0, 0, 0));
        page.addView(body);
        return scroll(page);
    }

    private boolean playing(StoryBook.Entry e) {
        NarrationLogic.Poi p = TourService.story();
        return p != null && p.id == e.poi.id;
    }

    private void listen(StoryBook.Entry e) {
        if (playing(e)) command(TourService.paused ? TourService.ACTION_RESUME : TourService.ACTION_PAUSE);
        else if (TourService.running)
            startService(new Intent(this, TourService.class).setAction(TourService.ACTION_STORY).putExtra(TourService.EXTRA_STORY, e.poi.id));
        else launch(true, e.poi.id);
    }

    // ---------- 6. réglages ----------

    private View settings() {
        android.content.SharedPreferences options = getSharedPreferences("tour-options", 0);
        LinearLayout first = ui.column(), second = ui.column();
        first.addView(ui.heading("Affichage", 24), ui.wide(16));
        first.addView(choices(new String[]{"Sombre", "Plein soleil"}, ui.sun ? 1 : 0, true, at -> {
            options.edit().putBoolean("soleil", at == 1).apply();
            recreate();
        }), ui.wide(10));

        boolean free = !TourService.running;
        first.addView(ui.heading("Pause entre les récits", 24), ui.wide(24));
        first.addView(choices(new String[]{"15 s", "1 min", "3 min"}, options.getInt("pause", 0), free,
                at -> { options.edit().putInt("pause", at).apply(); draw(); refresh(); }), ui.wide(10));
        first.addView(toggle(options, "Petite musique avant chaque récit", "musique"), ui.wide(16));
        first.addView(toggle(options, "Blagues entre les récits", "blagues"), ui.wide(8));
        first.addView(ui.note("De temps en temps, au hasard, avec la voix du conteur. Jamais juste avant un lieu à voir.", 14), ui.wide(0));
        Switch wiki = toggle(options, "Ajout de lieux Wikipédia", "wikipedia");
        ui.enable(wiki, free);
        first.addView(wiki, ui.wide(16));
        first.addView(ui.note(free ? "Pour les lieux que le conteur n’a pas encore enregistrés. Désactivé : seulement les récits du conteur, et le silence ailleurs."
                : "La pause et Wikipédia se changent quand la visite est arrêtée.", 14), ui.wide(0));

        first.addView(ui.heading("Trajet et voix", 24), ui.wide(24));
        tripSummary = ui.note("", 14);
        first.addView(tripSummary, ui.wide(8));
        tripButton = ui.secondary("Préparer un autre trajet");
        tripButton.setOnClickListener(v -> startActivity(new Intent(this, TripActivity.class)));
        first.addView(tripButton, ui.wide(10));
        Button books = ui.secondary("Bibliothèque du conteur");
        books.setOnClickListener(v -> startActivity(new Intent(this, LibraryActivity.class)));
        first.addView(books, ui.wide(10));
        Button qwen = ui.secondary("Avancé · Voix Qwen");
        qwen.setOnClickListener(v -> startActivity(new Intent(this, QwenActivity.class)));
        first.addView(qwen, ui.wide(10));

        second.addView(ui.heading("Historique des récits écoutés", 24), ui.wide(ui.landscape ? 16 : 28));
        List<HistoryStore.Entry> told = HistoryStore.entries(this);
        if (told.isEmpty()) second.addView(ui.note("Aucun récit écouté pour le moment.", 15), ui.wide(8));
        for (int i = told.size() - 1, n = 0; i >= 0 && n < 300; i--, n++) second.addView(history(told.get(i)));
        if (!told.isEmpty()) {
            Button reset = ui.secondary("Oublier les récits écoutés");
            reset.setOnClickListener(v -> confirmReset());
            second.addView(reset, ui.wide(16));
        }
        second.addView(ui.note("Textes de la bibliothèque écrits d’après Wikipédia, autres lieux lus dans Wikipédia (licence CC BY-SA 4.0). Tracé : © contributeurs OpenStreetMap (ODbL).", 13), ui.wide(20));
        Button fonts = ui.quiet("Licences des polices");
        fonts.setOnClickListener(v -> {
            try { new AlertDialog.Builder(this).setTitle("Licences des polices").setMessage(StoryBook.read(this, "licences-polices.txt")).setPositiveButton("Fermer", null).show(); }
            catch (IOException ignored) { }
        });
        second.addView(fonts, ui.box(-2, -2, 0, 0, 0, 0, 0));
        Button credits = ui.quiet("Crédits des images et de la carte");
        credits.setOnClickListener(v -> {
            try { new AlertDialog.Builder(this).setTitle("Crédits visuels").setMessage(StoryBook.read(this, "design-credits.txt")).setPositiveButton("Fermer", null).show(); }
            catch (IOException ignored) { }
        });
        second.addView(credits, ui.wide(0));

        LinearLayout page = ui.column();
        page.setPadding(ui.dp(20), ui.dp(12), ui.dp(20), ui.dp(26));
        page.addView(ui.heading("Réglages", 34));
        if (ui.landscape) {
            LinearLayout halves = new LinearLayout(this);
            halves.addView(first, ui.box(0, -2, 1, 0, 0, 16, 0));
            halves.addView(second, ui.box(0, -2, 1, 16, 0, 0, 0));
            page.addView(halves);
        } else {
            page.addView(first);
            page.addView(second);
        }
        return scroll(page);
    }

    private Switch toggle(android.content.SharedPreferences options, String label, String key) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setTypeface(ui.bold);
        s.setTextSize(16);
        s.setTextColor(ui.text);
        s.setMinHeight(ui.dp(56));
        s.setChecked(options.getBoolean(key, true));
        s.setOnCheckedChangeListener((b, on) -> options.edit().putBoolean(key, on).apply());
        return s;
    }

    private View choices(String[] labels, int chosen, boolean enabled, java.util.function.IntConsumer pick) {
        LinearLayout row = ui.row();
        for (int i = 0; i < labels.length; i++) {
            int at = i;
            Button b = ui.secondary(labels[i]);
            b.setTextSize(16);
            if (i == chosen) {
                b.setTextColor(ui.onAmber);
                b.setBackground(ui.press(ui.shape(ui.amber, 14, 0), 14));
                b.setContentDescription(labels[i] + ", choisi");
            }
            b.setOnClickListener(v -> { if (at != chosen) pick.accept(at); });
            ui.enable(b, enabled);
            row.addView(b, ui.box(0, -2, 1, i == 0 ? 0 : 8, 0, 0, 0));
        }
        return row;
    }

    private View history(HistoryStore.Entry h) {
        StoryBook.Entry e = SimulationStories.isStory(h.id) ? book.find(h.id) : null;
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(48));
        row.addView(ui.text(e == null ? h.title : e.name, 16), ui.box(0, -2, 1, 0, 0, 12, 0));
        row.addView(ui.note(new java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.FRANCE).format(new java.util.Date(h.time)), 14));
        row.setBackground(ui.press(null, 8));
        row.setFocusable(true);
        row.setOnClickListener(v -> { if (e != null) open(e); else openUrl(h.url()); });
        return row;
    }

    // ---------- mise à jour ----------

    /** Message à lire sur l'accueil. */
    private void say(String message) {
        TourService.lastStatus = message;
        if (screen != Screen.ACCUEIL) Toast.makeText(this, message, Toast.LENGTH_LONG).show();
        refresh();
    }

    private void refresh() {
        boolean running = TourService.running;
        if (running != wasRunning) {
            wasRunning = running;
            if (running && !TourService.single) { show(Screen.CONDUITE); return; }
            if (!running && screen == Screen.CONDUITE) { show(Screen.ACCUEIL); return; }
        }
        if (!wanted().equals(shown)) draw();

        boolean qwen = QwenFiles.running(this), busy = PrepareService.running || qwen;
        if (statusView != null) {
            String s = qwen ? QwenFiles.state(this) : PrepareService.running ? PrepareService.status : TourService.lastStatus;
            boolean useful = !running && !s.isEmpty() && !s.startsWith(READY);
            statusView.setText(s);
            statusView.setVisibility(useful ? View.VISIBLE : View.GONE);
        }
        if (startButton != null) {
            startButton.setText(running ? "Revenir à la conduite" : "Démarrer la visite");
            simButton.setText(running ? "Arrêter la visite" : "Écouter sans rouler");
            ui.enable(startButton, !busy);
            ui.enable(simButton, !busy);
        }
        if (voiceButton != null) voiceButton.setVisibility(TourService.voiceMissing ? View.VISIBLE : View.GONE);
        if (locationButton != null) locationButton.setVisibility(running && TourService.locationOff ? View.VISIBLE : View.GONE);
        if (tripSummary != null) {
            TripStore.Trip trip = TripStore.load(this);
            boolean used = trip != null && TripStore.enabled(this), home = screen == Screen.ACCUEIL;
            tripSummary.setText(trip == null ? "Aucun autre trajet téléchargé." : home ? "Aussi prêt : " + trip.from + " → " + trip.to + " · " + trip.places.size() + " récits"
                    : trip.summary() + (used ? (TripStore.offlineOnly(this) ? "\nHors ligne uniquement" : "\nComplété en ligne") : "\nNon utilisé"));
            tripSummary.setVisibility(home && !used ? View.GONE : View.VISIBLE);
        }
        if (tripButton != null) tripButton.setText(PrepareService.running ? "Voir ou annuler le téléchargement" : "Préparer un autre trajet");
        tick();
    }

    /** Ce qui bouge pendant la lecture : avancement, côté, distance. */
    private void tick() {
        if (screen == Screen.CONDUITE && !wanted().equals(shown)) { draw(); }
        boolean paused = TourService.paused;
        if (whereView != null) {
            StoryCue.Where w = TourService.where();
            Ui.put(whereView, w == null ? "" : w.label.replace("à ", "à\u00a0"));
            int a = w == null ? 0 : w.arrow;
            String label = w == null ? "" : w.label;
            int icon = label.startsWith("Derrière") ? R.drawable.rc_derriere : a == -1 ? R.drawable.rc_gauche
                    : a == 1 ? R.drawable.rc_droite : a == 2 ? R.drawable.rc_devant : R.drawable.rc_autour;
            if (arrow.getTag() == null || !arrow.getTag().equals(icon)) { arrow.setImageResource(icon); arrow.setTag(icon); }
        }
        if (pauseLabel != null && !(paused ? "Reprendre" : "Pause").contentEquals(pauseLabel.getText())) {
            Ui.put(pauseLabel, paused ? "Reprendre" : "Pause");
            pauseIcon.setImageResource(paused ? R.drawable.ic_lecture : R.drawable.ic_pause);
        }
        if (pauseButton != null) Ui.put(pauseButton, paused ? "Reprendre" : "Pause");
        if (replayButton != null) ui.enable(replayButton, TourService.canReplay);
        if (skipButton != null) ui.enable(skipButton, TourService.narrating);
        if (nextView != null) {
            NarrationLogic.Poi p = TourService.nextStory();
            StoryBook.Entry e = p == null ? null : book.find(p.id);
            Countdown.Next up = TourService.countdown();
            String name = e != null ? e.name : p == null ? "" : p.title.replaceAll("\\s*\\(.*\\)$", "");
            Ui.put(nextView, TourService.locationOff ? "GPS désactivé" : p == null ? "Le conteur reste à l’écoute." : name);
            String count = TourService.locationOff ? "" : countdown.show(up, android.os.SystemClock.elapsedRealtime());
            Ui.put(countView, count);
            countView.setVisibility(count.isEmpty() ? View.GONE : View.VISIBLE);
            String s = paused ? "Visite en pause" : TourService.locationOff ? "À réactiver à l’arrêt."
                    : TourService.voiceMissing ? "La voix française est à préparer à l’arrêt."
                    : p == null ? "La visite continue. Le prochain lieu viendra à vous."
                    : up != null && up.preparing ? "La voix se prépare."
                    : count.isEmpty() ? "Le récit se déclenchera à l’approche du lieu." : "Temps estimé à votre vitesse actuelle.";
            Ui.put(noteView, s);
            noteView.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        }
        if (map != null) map.setCar(TourService.car());
        if (seek == null) return;

        StoryBook.Entry open = screen == Screen.FICHE ? book.entries.get(sheet - 1) : null;
        boolean here = open == null || playing(open);
        if (listenButton != null) {
            Ui.put(listenButton, !here ? "Écouter" : paused ? "Reprendre" : "Pause");
            ui.enable(listenButton, !PrepareService.running);
        }
        int length = TourService.duration();
        if (length > 0 && here) seek.setMax(length);
        if (screen == Screen.FICHE) progressBox.setVisibility(here ? View.VISIBLE : View.GONE);
        else progressBox.setVisibility(seek.getMax() > 0 ? View.VISIBLE : View.INVISIBLE);
        if (!here) return;
        Ui.put(total, StoryBook.clock(seek.getMax()));
        Ui.put(noteView, paused ? "En pause" : "");
        if (!seeking) {
            seek.setProgress(TourService.position() / 1000 * 1000);
            Ui.put(elapsed, StoryBook.clock(TourService.position()));
        }
    }

    // ---------- démarrage ----------

    private void startRealTour() {
        boolean fine = granted(Manifest.permission.ACCESS_FINE_LOCATION);
        boolean coarse = granted(Manifest.permission.ACCESS_COARSE_LOCATION);
        List<String> needed = new ArrayList<>();
        if (!fine) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION);
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION);
        }
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (needed.isEmpty() || (coarse && !shouldAskAgain())) {
            launch(false, 0);
        } else {
            requestPermissions(needed.toArray(new String[0]), REQ_LOCATION);
        }
    }

    /** Évite de redemander sans fin la position exacte si l'utilisateur a choisi l'approximative. */
    private boolean shouldAskAgain() {
        return shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION);
    }

    private void startSimulation() {
        if (Build.VERSION.SDK_INT >= 33 && !granted(Manifest.permission.POST_NOTIFICATIONS)) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIF_SIM);
        } else {
            launch(true, 0);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQ_NOTIF_SIM) {
            launch(true, 0); // la notification est facultative
            return;
        }
        if (requestCode != REQ_LOCATION) return;
        if (granted(Manifest.permission.ACCESS_FINE_LOCATION)) {
            launch(false, 0);
        } else if (granted(Manifest.permission.ACCESS_COARSE_LOCATION)) {
            Toast.makeText(this, "Position approximative : les annonces seront moins précises.",
                    Toast.LENGTH_LONG).show();
            launch(false, 0);
        } else {
            say("Sans localisation, vous pouvez seulement écouter sans rouler. "
                    + "Autorisez la localisation dans les réglages de l'application.");
            new AlertDialog.Builder(this)
                    .setTitle("Localisation refusée")
                    .setMessage("Route Contée a besoin de votre position pour savoir quels lieux raconter.")
                    .setPositiveButton("Ouvrir les réglages", (d, w) -> openAppSettings())
                    .setNegativeButton("Plus tard", null)
                    .show();
        }
    }

    /** @param story récit à écouter seul, ou 0 pour toute la visite */
    private void launch(boolean simulate, long story) {
        if (PrepareService.running || QwenFiles.running(this)) {
            say("Attendez la fin de la préparation ou annulez-la.");
            return;
        }
        if (!simulate) {
            LocationManager lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            String provider = granted(Manifest.permission.ACCESS_FINE_LOCATION)
                    ? LocationManager.GPS_PROVIDER : LocationManager.NETWORK_PROVIDER;
            if (!lm.isProviderEnabled(provider)) {
                say("Activez la localisation puis relancez la visite.");
                openSettings(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
                return;
            }
        }
        Intent intent = new Intent(this, TourService.class);
        intent.putExtra(TourService.EXTRA_SIMULATE, simulate).putExtra(TourService.EXTRA_STORY, story);
        try {
            startForegroundService(intent); // appelé depuis l'écran visible
        } catch (Exception e) {
            say("Impossible de démarrer la visite. Réessayez.");
        }
    }

    // ---------- actions secondaires ----------

    private void confirmReset() {
        if (TourService.running) {
            Toast.makeText(this, "Arrêtez la visite avant d’effacer l’historique.", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Oublier l'historique ?")
                .setMessage("Tous les lieux déjà racontés pourront être racontés à nouveau. "
                        + "Cette action est définitive.")
                .setPositiveButton("Oublier", (d, w) -> {
                    if (TourService.running) return;
                    HistoryStore.clear(this);
                    show(Screen.REGLAGES);
                    Toast.makeText(this, "Historique effacé", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Annuler", null)
                .show();
    }

    private void openVoiceInstall() {
        try {
            startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA));
        } catch (ActivityNotFoundException e) {
            openSettings("com.android.settings.TTS_SETTINGS");
        }
    }

    private void openAppSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", getPackageName(), null)));
        } catch (ActivityNotFoundException ignored) { }
    }

    private void openSettings(String action) {
        try {
            startActivity(new Intent(action));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Réglage introuvable sur ce téléphone.", Toast.LENGTH_SHORT).show();
        }
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "Aucun navigateur disponible.", Toast.LENGTH_SHORT).show();
        }
    }

    private boolean granted(String permission) {
        return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED;
    }
}
