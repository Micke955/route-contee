package com.routecontee.app;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Les récits du conteur tels que l'écran les montre : nom court et durée des enregistrements inclus. */
final class StoryBook {
    static final String NAMES = "noms-recits.txt";

    static final class Entry {
        final int number;
        final NarrationLogic.Poi poi;
        final String name;
        final int seconds;
        Entry(int number, NarrationLogic.Poi poi, String name, int seconds) {
            this.number = number; this.poi = poi; this.name = name; this.seconds = seconds;
        }
    }

    final List<Entry> entries;
    final int minutes;
    private static StoryBook cached;

    private StoryBook(List<Entry> entries) {
        this.entries = Collections.unmodifiableList(entries);

        int total = 0;
        for (Entry e : entries) total += e.seconds;
        minutes = Math.round(total / 60f);
    }

    /** Une ligne « nom | secondes » par récit, dans le même ordre que les récits. */
    static StoryBook parse(String stories, String names) {
        List<NarrationLogic.Poi> all = SimulationStories.parse(stories);
        String[] lines = names.trim().replace("\r", "").split("\n");
        if (lines.length != all.size()) throw new IllegalArgumentException(lines.length + " noms pour " + all.size() + " récits");
        List<Entry> out = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String[] part = lines[i].split("\\|");
            out.add(new Entry(i + 1, all.get(i), part[0].trim(), Integer.parseInt(part[1].trim())));
        }
        return new StoryBook(out);
    }

    static StoryBook get(Context c) {
        if (cached == null) {
            try { cached = parse(read(c, SimulationStories.ASSET), read(c, NAMES)); }
            catch (IOException e) { throw new IllegalStateException(e); } // fichiers inclus dans l'application
        }
        return cached;
    }

    static String read(Context c, String asset) throws IOException {
        try (InputStream in = c.getAssets().open(asset)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int n;
            while ((n = in.read(buffer)) > 0) out.write(buffer, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** Accepte aussi les anciens identifiants de l’historique. */
    Entry find(long id) {
        for (Entry e : entries) if (e.poi.id == id || SimulationStories.visitId(e.poi.id) == id) return e;
        return null;
    }

    static boolean told(Context c, Entry e) {
        return HistoryStore.isTold(c, e.poi.id) || HistoryStore.isTold(c, SimulationStories.visitId(e.poi.id));
    }

    static String length(int seconds) {
        if (seconds < 60) return seconds + " s";
        return seconds / 60 + " min" + (seconds % 60 == 0 ? "" : " " + (seconds % 60 < 10 ? "0" : "") + seconds % 60);
    }

    static String clock(int ms) {
        int s = Math.max(0, ms) / 1000;
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }
}
