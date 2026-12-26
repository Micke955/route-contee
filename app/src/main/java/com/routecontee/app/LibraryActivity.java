package com.routecontee.app;

import android.app.Activity;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Départements déjà enregistrés : télécharger avant de partir, écouter chez soi. */
public final class LibraryActivity extends Activity {
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Ui ui;
    private LinearLayout list;
    private TextView status;
    private String open = "";
    private boolean busy;
    private MediaPlayer player;
    private AudioFocusRequest focus;
    private long playing;

    @Override public void onCreate(Bundle state) {
        Ui.theme(this);
        super.onCreate(state);
        ui = new Ui(this);
        LinearLayout page = ui.page(this);
        ui.label(page, "Bibliothèque du conteur", 27);
        ui.label(page, "Des récits déjà enregistrés, département par département. En voiture, ceux des environs se téléchargent tout seuls. "
                + "Vous pouvez aussi les prendre avant de partir. Là où ils existent, le téléphone ne calcule plus aucune voix Qwen.", 16);
        status = ui.label(page, "", 15);
        list = ui.column();
        page.addView(list, ui.wide(8));
        if (state != null) open = state.getString("open", "");
        load(true);
    }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); out.putString("open", open); }
    @Override protected void onPause() { stop(); super.onPause(); }
    @Override protected void onDestroy() { worker.shutdownNow(); main.removeCallbacksAndMessages(null); super.onDestroy(); }

    private void load(boolean fresh) {
        if (fresh) status.setText("Recherche des départements…");
        worker.execute(() -> {
            try {
                List<Library.Department> all = Library.departments(this, fresh);
                List<Library.Story> stories = open.isEmpty() ? null : Library.stories(this, open, fresh);
                main.post(() -> show(all, stories));
            } catch (IOException e) {
                main.post(() -> status.setText("Liste indisponible sans réseau. Réessayez plus tard."));
            }
        });
    }

    private void show(List<Library.Department> all, List<Library.Story> stories) {
        if (!busy) status.setText(all.isEmpty() ? "Aucun département pour le moment." : "");
        list.removeAllViews();
        for (Library.Department d : all) {
            Button b = ui.secondary(d.name + " (" + d.code + ") · " + d.count + " récits");
            b.setOnClickListener(v -> { stop(); open = open.equals(d.code) ? "" : d.code; load(true); });
            list.addView(b, ui.wide(10));
            if (!d.code.equals(open) || stories == null) continue;
            int ready = 0;
            for (Library.Story s : stories) if (Library.ready(this, s)) ready++;
            if (ready < stories.size()) {
                Button get = ui.primary("Tout télécharger");
                get.setOnClickListener(v -> download(stories));
                ui.enable(get, !busy);
                list.addView(get, ui.wide(10));
            }
            list.addView(ui.note(ready + " / " + stories.size() + " prêts sur ce téléphone", 14), ui.wide(8));
            for (Library.Story s : stories) list.addView(row(s), ui.wide(4));
        }
    }

    private LinearLayout row(Library.Story s) {
        LinearLayout row = ui.row();
        row.setMinimumHeight(ui.dp(56));
        LinearLayout middle = ui.column();
        middle.addView(ui.strong(s.poi.title, 16));
        middle.addView(ui.note(StoryBook.length(s.seconds) + (HistoryStore.isTold(this, s.poi.id) ? " · écouté en route" : ""), 14));
        row.addView(middle, ui.box(0, -2, 1, 0, 0, 10, 0));
        TextView action = ui.strong(playing == s.poi.id ? "Arrêter" : "Écouter", 15);
        action.setTextColor(ui.sun ? ui.text : ui.amber);
        row.addView(action);
        row.setBackground(ui.press(null, 10));
        row.setFocusable(true);
        row.setOnClickListener(v -> { if (playing == s.poi.id) { stop(); load(false); } else listen(s); });
        return row;
    }

    private void download(List<Library.Story> stories) {
        if (busy) return;
        busy = true;
        worker.execute(() -> {
            String end = "Tous les récits sont prêts, même sans réseau.";
            try {
                int n = 0;
                for (Library.Story s : stories) {
                    int at = ++n;
                    main.post(() -> status.setText("Téléchargement " + at + " / " + stories.size()));
                    Library.fetch(this, s);
                }
            } catch (IOException e) { end = "Téléchargement interrompu. Touchez de nouveau pour continuer."; }
            String message = end;
            main.post(() -> { busy = false; load(false); main.postDelayed(() -> status.setText(message), 300); });
        });
        load(false);
    }

    private void listen(Library.Story s) {
        stop();
        if (TourService.running) { status.setText("Arrêtez la visite pour écouter un récit ici."); return; }
        status.setText(Library.ready(this, s) ? "" : "Téléchargement du récit…");
        playing = s.poi.id;
        worker.execute(() -> {
            try {
                Library.fetch(this, s);
                main.post(() -> { if (playing == s.poi.id && !isFinishing()) play(s); });
            } catch (IOException e) {
                main.post(() -> { playing = 0; status.setText("Récit indisponible sans réseau."); });
            }
        });
    }
    private void play(Library.Story s) {
        status.setText("");
        AudioAttributes speech = new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();
        focus = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(speech)
                .setOnAudioFocusChangeListener(change -> { if (change < 0) { stop(); load(false); } }, main).build();
        if (((AudioManager) getSystemService(AUDIO_SERVICE)).requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) { focus = null; playing = 0; return; }
        try {
            player = new MediaPlayer();
            player.setAudioAttributes(speech);
            player.setDataSource(Library.audio(this, s).getPath());
            player.setOnPreparedListener(MediaPlayer::start);
            player.setOnCompletionListener(p -> { stop(); load(false); });
            player.setOnErrorListener((p, a, b) -> { stop(); load(false); return true; });
            player.prepareAsync();
        } catch (IOException e) { stop(); }
        load(false);
    }
    private void stop() {
        playing = 0;
        if (player != null) { player.release(); player = null; }
        if (focus != null) { ((AudioManager) getSystemService(AUDIO_SERVICE)).abandonAudioFocusRequest(focus); focus = null; }
    }
}
