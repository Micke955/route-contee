package com.routecontee.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Mémoire persistante des lieux racontés, partagée entre l'écran et le service.
 * Les accès à la mémoire sont synchronisés. Aucun ancien identifiant n’est évincé.
 */
public final class HistoryStore {

    public static final class Entry {
        public final long id;
        public final String title;
        public final long time;

        Entry(long id, String title, long time) {
            this.id = id;
            this.title = title;
            this.time = time;
        }

        public String url() {
            if (SimulationStories.isStory(id)) {
                // Récit original : pas d’article associé, on ouvre une recherche sur son titre.
                return "https://www.google.com/search?q=" + android.net.Uri.encode(title);
            }
            return article(id, title);
        }
    }

    /** Page Wikipédia du récit. Ceux placés à la main n'ont pas de numéro d'article : on cherche leur titre. */
    static String article(long id, String title) {
        return id >= 900_000_000L && id < 10_000_000_000L ? "https://fr.wikipedia.org/w/index.php?search=" + android.net.Uri.encode(title)
                : "https://fr.wikipedia.org/?curid=" + id;
    }

    private static final String PREFS = "routecontee";
    private static final String KEY = "history_v1";


    private static List<Entry> entries;
    private static Set<Long> ids;

    private HistoryStore() { }

    private static void load(Context c) {
        if (entries != null) return;
        entries = new ArrayList<>();
        ids = new HashSet<>();
        String raw = prefs(c).getString(KEY, "[]");
        try {
            JSONArray a = new JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Entry e = new Entry(o.getLong("id"), o.optString("t", ""), o.optLong("at", 0));
                entries.add(e);
                ids.add(e.id);
            }
        } catch (Exception ignored) {
            // Données illisibles : on repart d'un historique vide plutôt que de planter.
        }
    }

    public static synchronized boolean isTold(Context c, long id) {
        load(c);
        if (ids.contains(id)) return true;
        for (long twin : Twins.of(id)) if (ids.contains(twin)) return true; // la même histoire, racontée autrement
        return false;
    }

    /** Enregistré AVANT la lecture : un récit interrompu reste mémorisé. */
    public static synchronized boolean markTold(Context c, long id, String title) {
        load(c);
        if (ids.contains(id)) return true;
        ids.add(id);
        entries.add(new Entry(id, title, System.currentTimeMillis()));
        if (save(c)) return true;
        entries.remove(entries.size() - 1);
        ids.remove(id);
        return false;
    }

    public static synchronized List<Entry> entries(Context c) {
        load(c);
        return new ArrayList<>(entries);
    }

    public static synchronized void clear(Context c) {
        load(c);
        entries.clear();
        ids.clear();
        save(c);
    }

    private static boolean save(Context c) {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : entries) {
                a.put(new JSONObject().put("id", e.id).put("t", e.title).put("at", e.time));
            }
        } catch (Exception ignored) { }
        // commit() : écriture garantie même si le service est arrêté juste après.
        return prefs(c).edit().putString(KEY, a.toString()).commit();
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
