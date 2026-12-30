package com.routecontee.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Explorer, département et fiche : données et voix réelles de la bibliothèque existante. */
public final class LibraryActivity extends Activity {
    private static final class Catalog {
        final String code, name;
        Catalog(String code, String name) { this.code = code; this.name = name; }
    }
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final List<Catalog> catalog = new ArrayList<>();
    private final Map<String, Library.Department> published = new HashMap<>();
    private final Map<String, List<Library.Story>> contents = new HashMap<>();
    private final Map<String, Integer> counts = new HashMap<>();
    private Ui ui;
    private LinearLayout root, page;
    private TextView status;
    private ProgressBar downloadProgress;
    private TextView downloadLabel;
    private Button downloadButton, listen;
    private String open = "", tab = "carte", selected = "18", downloadCode = "", message = "";
    private long storyId, playing;
    private boolean busy, resumed, paused, preparing;
    private MediaPlayer player;
    private final MascotAudio mascotAudio = new MascotAudio();
    private AudioFocusRequest focus;
    private int loadGeneration, playGeneration;

    @Override public void onCreate(Bundle state) {
        Ui.theme(this); super.onCreate(state); ui = new Ui(this);
        open = state == null ? getIntent().getStringExtra("department") : state.getString("open", "");
        if (open == null) open = "";
        if (state != null) { tab = state.getString("tab", "carte"); selected = state.getString("selected", "18"); storyId = state.getLong("story", 0); }
        if (state == null) storyId = getIntent().getLongExtra("story",0);
        contents.put(Library.INCLUDED, Library.included(this));
        try {
            String[] lines = StoryBook.read(this, "departements-design.tsv").split("\n");
            for (int i = 1; i < lines.length; i++) { String[] p = lines[i].split("\t"); if (p.length >= 2) catalog.add(new Catalog(p[1], p[0])); }
            for (Library.Department d : Library.departments(this, false)) published.put(d.code, d);
        } catch (IOException ignored) { message = "Le catalogue sera chargé dès que le réseau sera disponible."; }
        render();
        load(false);
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out); out.putString("open", open); out.putString("tab", tab); out.putString("selected", selected); out.putLong("story", storyId);
    }
    @Override protected void onResume() { super.onResume(); resumed = true; if (ui != null) render(); }
    @Override protected void onPause() { resumed = false; stop(); super.onPause(); }
    @Override protected void onDestroy() { loadGeneration++; mascotAudio.close(); worker.shutdownNow(); main.removeCallbacksAndMessages(null); super.onDestroy(); }
    @android.annotation.SuppressLint("GestureBackNavigation")
    @Override public void onBackPressed() { back(); }
    private void back() {
        stop();
        if (storyId != 0) storyId = 0;
        else if (!open.isEmpty()) open = "";
        else { finish(); return; }
        render();
    }
    private Catalog info(String code) { for (Catalog c : catalog) if (c.code.equals(code)) return c; return new Catalog(code, code); }
    private void navigateMain(String screen) {
        startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("screen", screen));
        finish();
    }
    private void render() {
        if (isFinishing() || isDestroyed()) return;
        root = ui.column(); root.setBackgroundColor(ui.back); ui.bars(this, ui.surface);
        LinearLayout header = ui.row(); header.setPadding(ui.dp(12), 0, ui.dp(12), 0);
        Button back = ui.quiet("‹ Retour"); back.setOnClickListener(v -> back()); header.addView(back);
        TextView title = ui.heading(storyId != 0 ? "Le récit" : open.isEmpty() ? "Explorer la France" : Library.INCLUDED.equals(open) ? "Récits inclus" : "Le département", 25);
        header.addView(title, ui.box(0, -2, 1, 8, 0, 0, 0));
        root.addView(header, ui.box(-1, -2, 0, 0, 4, 0, 4));
        page = ui.column(); page.setPadding(ui.dp(20), ui.dp(16), ui.dp(20), ui.dp(24));
        ScrollView scroll = new ScrollView(this); scroll.setFillViewport(true); scroll.addView(page);
        root.addView(scroll, ui.box(-1, 0, 1, 0, 0, 0, 0));
        status = ui.note(message, 13); status.setVisibility(message.isEmpty() ? View.GONE : View.VISIBLE); page.addView(status, ui.wide(0));
        downloadButton = null; downloadProgress = null; downloadLabel = null; listen = null;
        if (storyId != 0) story(); else if (!open.isEmpty()) department(); else explorer();
        LinearLayout nav = ui.row(); nav.setBackgroundColor(ui.surface);
        String[] names = {"Accueil", "Explorer", "Trajet", "Réglages"}, targets = {"ACCUEIL", "", "TRAJET", "REGLAGES"};
        for (int i = 0; i < names.length; i++) {
            final String target = targets[i]; Button b = ui.quiet(names[i]); b.setTextSize(11); b.setPadding(ui.dp(2), ui.dp(4), ui.dp(2), ui.dp(4));
            if (i == 1) b.setTextColor(ui.sun ? 0xFF7C4200 : ui.amber);
            b.setOnClickListener(v -> { if (target.isEmpty()) { stop(); open = ""; storyId = 0; render(); } else navigateMain(target); });
            nav.addView(b, ui.box(0, 56, 1, 0, 0, 0, 0));
        }
        root.addView(new DownloadBar(ui)); root.addView(nav); setContentView(root);
    }
    private void explorer() {
        page.addView(ui.heading("La France à l’oreille", 36), ui.wide(0));
        int total = 0; for (Library.Department d : published.values()) total += d.count;
        page.addView(ui.note(catalog.size() + " départements · " + total + " récits publiés", 13), ui.wide(8));
        LinearLayout tabs = ui.row();
        for (String value : new String[]{"carte", "liste", "prets"}) {
            Button b = ui.secondary(value.equals("carte") ? "Carte" : value.equals("liste") ? "Liste" : "Téléchargés");
            b.setTextSize(12); if (tab.equals(value)) { b.setTextColor(ui.onAmber); b.setBackground(ui.shape(ui.amber, 14, 0)); }
            b.setOnClickListener(v -> { tab = value; render(); }); tabs.addView(b, ui.box(0, -2, 1, value.equals("carte") ? 0 : 6, 0, 0, 0));
        }
        page.addView(tabs, ui.wide(16));
        Button included = ui.secondary(contents.get(Library.INCLUDED).size()+" récits inclus · hors ligne");
        included.setOnClickListener(v -> { stop(); open=Library.INCLUDED; storyId=0; message=""; render(); });
        page.addView(included,ui.wide(10));
        if (tab.equals("carte")) {
            page.addView(new DepartmentMap(ui, selected, counts, code -> { selected = code; render(); }), ui.box(-1, 300, 0, 0, 12, 0, 0));
            page.addView(ui.note("Touchez un département. La liste propose les mêmes lieux.", 12), ui.wide(6));
            page.addView(departmentRow(info(selected)), ui.wide(10));
        } else {
            int visible = 0;
            for (Catalog c : catalog) if (!tab.equals("prets") || counts.getOrDefault(c.code, 0) > 0) { page.addView(departmentRow(c), ui.wide(8)); visible++; }
            if (visible == 0) {
                page.addView(ui.heading("Votre bibliothèque voyage léger", 30), ui.wide(24));
                page.addView(ui.note("Aucun département téléchargé pour le moment.", 15), ui.wide(12));
                Button discover = ui.primary("Explorer les départements"); discover.setOnClickListener(v -> { tab = "liste"; render(); }); page.addView(discover, ui.wide(16));
            }
        }
    }
    private View departmentRow(Catalog c) {
        LinearLayout row = ui.row(); row.setPadding(ui.dp(12), ui.dp(12), ui.dp(12), ui.dp(12)); row.setMinimumHeight(ui.dp(72));
        row.setBackground(ui.press(ui.shape(ui.surface, 16, ui.line), 16));
        TextView code = ui.heading(c.code, 24); code.setTextColor(ui.sun ? 0xFF7C4200 : ui.amber); row.addView(code, ui.box(40, -2, 0, 0, 0, 10, 0));
        LinearLayout copy = ui.column(); copy.addView(ui.strong(c.name, 15)); Library.Department d = published.get(c.code);
        copy.addView(ui.note(d == null ? "Enregistrements à venir" : d.count + " récits" + (counts.getOrDefault(c.code, 0) > 0 ? " · " + counts.get(c.code) + " prêts" : ""), 12));
        row.addView(copy, ui.box(0, -2, 1, 0, 0, 0, 0)); row.setFocusable(true);
        row.setOnClickListener(v -> { stop(); open = c.code; storyId = 0; message = ""; render(); load(true); }); return row;
    }
    private void department() {
        if (Library.INCLUDED.equals(open)) {
            page.addView(ui.heading("Récits inclus",36));
            page.addView(ui.note("Les enregistrements originaux, à écouter librement, même sans réseau.",15),ui.wide(8));
            for (Library.Story s:contents.get(Library.INCLUDED)) storyRow(s);
            return;
        }
        Catalog c = info(open); Library.Department d = published.get(open);
        LinearLayout hero = ui.row(); LinearLayout copy = ui.column(); copy.addView(ui.note("DÉPARTEMENT " + c.code, 11)); copy.addView(ui.heading(c.name, 36), ui.wide(6));
        copy.addView(ui.note(d == null ? "Enregistrements à venir" : Math.max(d.count, contents.containsKey(open) ? contents.get(open).size() : 0) + " récits à découvrir", 13), ui.wide(8));
        hero.addView(copy, ui.box(0, -2, 1, 0, 0, 12, 0)); hero.addView(ui.illustration(Illustration.forDepartment(c.code), 22), ui.box(120, 144, 0, 0, 0, 0, 0)); page.addView(hero, ui.wide(0));
        if (d == null) { page.addView(ui.note("Ce département figure dans le catalogue. Ses enregistrements ne sont pas encore annoncés dans la bibliothèque publiée.", 15), ui.wide(20)); return; }
        List<Library.Story> stories = contents.get(open);
        if (stories == null || stories.isEmpty()) {
            page.addView(ui.note(stories == null ? "Chargement des récits…" : "La liste des récits n’est pas encore disponible sur ce téléphone. Connectez-vous pour la récupérer.", 15), ui.wide(16));
            if (stories != null) { Button retry = ui.secondary("Réessayer"); retry.setOnClickListener(v -> load(true)); page.addView(retry, ui.wide(12)); }
            return;
        }
        int ready = counts.getOrDefault(open, 0);
        downloadButton = ui.primary(ready >= stories.size() ? "Département téléchargé" : busy && downloadCode.equals(open) ? "Téléchargement en cours…" : ready > 0 ? "Reprendre le téléchargement" : "Tout télécharger");
        downloadButton.setEnabled(!busy && ready < stories.size()); downloadButton.setOnClickListener(v -> download(stories)); page.addView(downloadButton, ui.wide(16));
        downloadProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal); downloadProgress.setMax(stories.size()); downloadProgress.setProgress(ready);
        downloadProgress.setProgressTintList(android.content.res.ColorStateList.valueOf(ui.amber)); downloadProgress.setContentDescription("Récits téléchargés");
        page.addView(downloadProgress, ui.box(-1, 8, 0, 0, 12, 0, 0));
        downloadLabel = ui.note(ready + " / " + stories.size() + " récits prêts sur ce téléphone", 12); page.addView(downloadLabel, ui.wide(8));
        page.addView(ui.heading("Les récits", 28), ui.wide(24));
        for (Library.Story s : stories) storyRow(s);
    }
    private void storyRow(Library.Story s) {
        LinearLayout row = ui.row(); row.setPadding(ui.dp(8), ui.dp(12), ui.dp(8), ui.dp(12)); row.setMinimumHeight(ui.dp(72)); row.setBackground(ui.press(ui.shape(ui.surface, 16, ui.line), 16));
            row.addView(ui.photo(s.poi.title, 12, true), ui.box(62, 62, 0, 0, 0, 12, 0));
            LinearLayout body = ui.column(); body.addView(ui.strong(s.poi.title, 15));
            body.addView(ui.note(StoryBook.length(s.seconds) + (Library.ready(this, s) ? " · Prêt hors ligne" : " · À télécharger") + (heard(s) ? " · Écouté" : ""), 12));
            row.addView(body, ui.box(0, -2, 1, 0, 0, 0, 0)); row.setFocusable(true);
            row.setOnClickListener(v -> { stop(); storyId = s.poi.id; render(); }); page.addView(row, ui.wide(8));
    }
    private boolean heard(Library.Story s) {
        return HistoryStore.isTold(this,s.poi.id) || (s.included() && HistoryStore.isTold(this,SimulationStories.visitId(s.poi.id)));
    }
    private Library.Story selectedStory() { List<Library.Story> stories = contents.get(open); if (stories != null) for (Library.Story s : stories) if (s.poi.id == storyId) return s; return null; }
    private void story() {
        Library.Story s = selectedStory(); if (s == null) { page.addView(ui.note("Chargement du récit…", 15)); return; }
        page.addView(ui.photo(s.poi.title, 22, true), ui.box(-1, ui.landscape ? 180 : 216, 0, 0, 0, 0, 0));
        page.addView(ui.note((s.included() ? "Récit inclus · Hors ligne" : info(open).name) + " · " + StoryBook.length(s.seconds), 13), ui.wide(14)); page.addView(ui.heading(s.poi.title, 36), ui.wide(8));
        listen = ui.primary(preparing ? "Préparation du récit…" : playing == s.poi.id ? paused ? "Reprendre" : "Pause" : "Écouter");
        listen.setEnabled(!preparing);
        listen.setOnClickListener(v -> {
            if (player != null && playing == s.poi.id) { if (paused) player.start(); else player.pause(); paused = !paused; listen.setText(paused ? "Reprendre" : "Pause"); }
            else listen(s);
        });
        if (MascotView.enabled(this)) {
            LinearLayout controls = ui.row();
            controls.setGravity(android.view.Gravity.CENTER_VERTICAL);
            controls.addView(new MascotView(this, () -> mascotAudio.mouth(player, resumed && !paused && !preparing)),
                    ui.box(88, 88, 0, 0, 0, 12, 0));
            controls.addView(listen, ui.box(0, -2, 1, 0, 0, 0, 0));
            page.addView(controls, ui.wide(16));
        } else page.addView(listen, ui.wide(16));
        Button locate = ui.secondary("Situer le lieu"); locate.setOnClickListener(v -> {
            Uri uri = Uri.parse("geo:" + s.poi.lat + "," + s.poi.lon + "?q=" + s.poi.lat + "," + s.poi.lon + "(" + Uri.encode(s.poi.title) + ")");
            try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (android.content.ActivityNotFoundException e) { new AlertDialog.Builder(this).setTitle(s.poi.title).setMessage("Latitude : " + s.poi.lat + "\nLongitude : " + s.poi.lon).setPositiveButton("Fermer", null).show(); }
        }); if (!Library.regional(s.poi.id)) page.addView(locate, ui.wide(8));
        TextView text = ui.text(s.poi.text, 16); text.setTextIsSelectable(true); text.setLineSpacing(0, 1.35f); page.addView(text, ui.wide(24));
        if (s.included()) return;
        Button source = ui.quiet("Article source et auteurs · Wikipédia");
        source.setOnClickListener(v -> { try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(HistoryStore.article(s.poi.id, s.poi.title)))); } catch (android.content.ActivityNotFoundException ignored) { } });
        page.addView(source, ui.wide(12));
        Button credits = ui.quiet("Sources du département · CC BY-SA 4.0");
        credits.setOnClickListener(v -> { try { new AlertDialog.Builder(this).setTitle("Sources et crédits").setMessage(StoryBook.read(this, "bibliotheque/SOURCES-" + s.department + ".md")).setPositiveButton("Fermer", null).show(); } catch (IOException ignored) { } });
        page.addView(credits, ui.wide(0));
    }
    private void load(boolean fresh) {
        int request = ++loadGeneration;
        final String requestedDepartment = open;
        worker.execute(() -> {
            try {
                List<Library.Department> departments = Library.departments(this, fresh);
                Map<String, Library.Department> next = new HashMap<>(); Map<String, List<Library.Story>> lists = new HashMap<>(); Map<String, Integer> totals = new HashMap<>();
                for (Library.Department d : departments) {
                    if (Thread.currentThread().isInterrupted()) return;
                    next.put(d.code, d); List<Library.Story> stories = Library.stories(this, d.code, fresh && d.code.equals(requestedDepartment)); lists.put(d.code, stories);
                    if (d.code.equals(requestedDepartment)) try { stories.addAll(Library.regional(this, java.util.Collections.singleton(d.code))); } catch (IOException ignored) { }
                    int n = 0; for (Library.Story s : stories) if (Library.ready(this, s)) n++; totals.put(d.code, n);
                }
                main.post(() -> { if (isDestroyed() || request != loadGeneration) return; published.clear(); published.putAll(next); contents.putAll(lists); counts.putAll(totals); render(); });
            } catch (IOException e) { main.post(() -> { if (!isDestroyed() && request == loadGeneration) { message = "Sans réseau : les récits téléchargés restent disponibles."; render(); } }); }
        });
    }
    private void download(List<Library.Story> stories) {
        if (busy) return; busy = true; downloadCode = open; final String code = open; render();
        worker.execute(() -> {
            String end = "Tous les récits sont prêts, même sans réseau.";
            int n = 0; for (Library.Story s : stories) if (Library.ready(this, s)) n++;
            try {
                for (Library.Story s : stories) {
                    if (Thread.currentThread().isInterrupted()) return;
                    if (!Library.ready(this, s)) { Library.fetch(this, s); n++; }
                    final int ready = n;
                    main.post(() -> {
                        if (isDestroyed()) return; counts.put(code, ready);
                        if (open.equals(code) && storyId == 0 && downloadProgress != null) { downloadProgress.setProgress(ready); downloadLabel.setText(ready + " / " + stories.size() + " récits prêts sur ce téléphone"); }
                    });
                }
            } catch (IOException e) { end = "Téléchargement interrompu. Reconnectez-vous puis reprenez : les récits terminés sont conservés."; }
            String result = end;
            main.post(() -> { if (!isDestroyed()) { busy = false; message = result; render(); } });
        });
    }
    private void listen(Library.Story s) {
        stop();
        if (TourService.running) { message = "Arrêtez la visite pour écouter un récit ici."; render(); return; }
        message = Library.ready(this, s) ? "" : "Téléchargement du récit…"; playing = s.poi.id; preparing = true; render();
        final int request = playGeneration;
        final List<Library.Story> departmentStories = contents.get(s.department);
        if (Library.ready(this, s)) { play(s); return; }
        worker.execute(() -> {
            try {
                Library.fetch(this, s);
                int n = 0;
                if (departmentStories != null) for (Library.Story entry : departmentStories) if (Library.ready(this, entry)) n++;
                final int readyCount = n;
                main.post(() -> {
                    if (isDestroyed()) return;
                    counts.put(s.department, readyCount);
                    if (request == playGeneration && resumed && playing == s.poi.id && storyId == s.poi.id) play(s);
                });
            }
            catch (IOException e) { main.post(() -> { if (!isDestroyed() && request == playGeneration && playing == s.poi.id) { stop(); message = "Récit indisponible sans réseau. Les enregistrements déjà téléchargés restent disponibles."; render(); } }); }
        });
    }
    private void play(Library.Story s) {
        message = "";
        AudioAttributes speech = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(speech)
                .setOnAudioFocusChangeListener(change -> { if (change < 0) { stop(); render(); } }, main).build();
        if (((AudioManager) getSystemService(AUDIO_SERVICE)).requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { focus = null; playing = 0; preparing = false; render(); return; }
        try {
            player = new MediaPlayer(); player.setAudioAttributes(speech);
            if (s.included()) {
                try (android.content.res.AssetFileDescriptor fd=getAssets().openFd(s.asset())) {
                    player.setDataSource(fd.getFileDescriptor(),fd.getStartOffset(),fd.getLength());
                }
            } else player.setDataSource(Library.audio(this, s).getPath());
            mascotAudio.source(this, s.included() ? s.asset() : Library.audio(this, s).getPath(), s.included());
            player.setOnPreparedListener(p -> { if (resumed && player == p && playing == s.poi.id) { p.start(); preparing = false; render(); } else stop(); });
            player.setOnCompletionListener(p -> { if(s.included()) HistoryStore.markTold(this,s.poi.id,s.poi.title); stop(); render(); }); player.setOnErrorListener((p, a, b) -> { stop(); message = "L’enregistrement ne peut pas être lu. Réessayez."; render(); return true; }); player.prepareAsync();
        } catch (IOException e) { stop(); message = "L’enregistrement ne peut pas être lu."; }
        render();
    }
    private void stop() {
        mascotAudio.clear();
        playGeneration++; playing = 0; paused = false; preparing = false;
        if (player != null) { player.release(); player = null; }
        if (focus != null) { ((AudioManager) getSystemService(AUDIO_SERVICE)).abandonAudioFocusRequest(focus); focus = null; }
    }
}
