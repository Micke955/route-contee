package com.routecontee.app;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Récits enregistrés d'avance avec la voix du conteur, rangés par département.
 * Listes sur la branche « bibliotheque » du dépôt, voix dans les versions « voix-NN ».
 */
final class Library {
    static final String INCLUDED = "inclus";
    static final String LISTS = "https://raw.githubusercontent.com/Micke955/route-contee/bibliotheque/";
    static final String VOICES = "https://github.com/Micke955/route-contee/releases/download/voix-";
    private static final double MARGIN = 0.45; // environ 50 km autour du département
    private static final long DAY = 24 * 3600_000L;
    /** Récits gardés prêts autour de la voiture, et distance parcourue avant de compléter. */
    static final double RADIUS = 50_000, STEP = 5_000;
    /** Largeur emportée de chaque côté d'une route choisie, et rayon autour de l'arrivée. */
    static final double ROADSIDE = 15_000, ARRIVAL = 25_000;
    /** Un seul téléchargement à la fois, que la demande vienne de la visite, de l'accueil ou de la bibliothèque. */
    private static final Object DOWNLOAD = new Object();

    static final class Department {
        final String code, name;
        final int count;
        private final double south, north, west, east;
        Department(String line) {
            String[] p = line.split("\t");
            code = p[0]; name = p[1];
            south = Double.parseDouble(p[2]); north = Double.parseDouble(p[3]); west = Double.parseDouble(p[4]); east = Double.parseDouble(p[5]);
            count = Integer.parseInt(p[6]);
            if (!code.matches("R?[0-9AB]{2,3}")) throw new IllegalArgumentException("Département illisible");
        }
        boolean near(double lat, double lon) {
            return lat > south - MARGIN && lat < north + MARGIN && lon > west - MARGIN * 1.55 && lon < east + MARGIN * 1.55;
        }
    }

    static final class Story {
        final NarrationLogic.Poi poi;
        final int seconds;
        final String department;
        Story(String department, String line) {
            String[] p = line.split("\t");
            this.department = department;
            seconds = Integer.parseInt(p[3]);
            poi = new NarrationLogic.Poi(Long.parseLong(p[0]), p[4], Double.parseDouble(p[1]), Double.parseDouble(p[2]), p[5],
                    seconds * 400, seconds); // les grands lieux, aux récits plus longs, passent en premier
        }
        Story(StoryBook.Entry e) { department=INCLUDED; seconds=e.seconds; poi=e.poi; }
        boolean included() { return INCLUDED.equals(department); }
        String asset() { return SimulationStories.RECORDINGS + "/" + SimulationStories.recording(poi.text); }
        /** Le nom suit le texte : un récit corrigé est téléchargé de nouveau. */
        String fileName() { return poi.id + "-" + SimulationStories.recording(poi.text); }
    }

    /** Histoires du pays : elles valent pour tout un département, pas pour un point de la carte. */
    private static final long REGION_FIRST = 910_000_000L, REGION_LAST = 919_999_999L;
    static final String REGION = "R";
    static boolean regional(long id) { return id >= REGION_FIRST && id <= REGION_LAST; }

    private Library() { }
    /** Collection originale, accessible hors ligne, jamais injectée dans les visites GPS. */
    static List<Story> included(Context c) {
        List<Story> out = new ArrayList<>();
        for (StoryBook.Entry e : StoryBook.get(c).entries) out.add(new Story(e));
        out.sort(Comparator.comparing(s -> s.poi.title, java.text.Collator.getInstance(java.util.Locale.FRANCE)));
        return out;
    }

    static List<Department> departments(String source) {
        List<Department> out = new ArrayList<>();
        for (String l : source.split("\n")) if (!l.trim().isEmpty()) out.add(new Department(l.trim()));
        return out;
    }
    static List<Story> stories(String department, String source) {
        List<Story> out = new ArrayList<>();
        for (String l : source.split("\n")) if (!l.trim().isEmpty()) out.add(new Story(department, l.trim()));
        return out;
    }
    /** Les plus proches d'abord, mais ce qui est derrière la voiture après tout ce qui l'attend devant. */
    static void aheadFirst(List<Story> list, double lat, double lon, double heading) {
        list.sort(Comparator.comparingDouble(s -> {
            double d = NarrationLogic.distance(lat, lon, s.poi.lat, s.poi.lon);
            boolean behind = !Double.isNaN(heading) && d > 3_000
                    && Math.abs(NarrationLogic.angleDiff(NarrationLogic.bearing(lat, lon, s.poi.lat, s.poi.lon), heading)) > 100;
            return behind ? d + RADIUS : d;
        }));
    }

    /** Vrai si un récit du conteur pas encore entendu arrive dans ce délai : inutile de calculer une autre voix. */
    static boolean soon(java.util.Collection<NarrationLogic.Poi> unheard, double lat, double lon, double heading, double speed, double seconds) {
        for (NarrationLogic.Poi p : unheard) if (NarrationLogic.secondsTo(p, lat, lon, heading, speed) < seconds) return true;
        return false;
    }

    private static File folder(Context c) {
        File d = new File(c.getFilesDir(), "bibliotheque");
        d.mkdirs();
        return d;
    }
    static File audio(Context c, Story s) { return new File(folder(c), s.fileName()); }
    static boolean ready(Context c, Story s) {
        if (s.included()) {
            try (android.content.res.AssetFileDescriptor fd=c.getAssets().openFd(s.asset())) {
                return fd.getLength()>10_000;
            } catch (IOException e) { return false; }
        }
        return audio(c, s).length() > 10_000;
    }

    /** Liste enregistrée sur le téléphone, rafraîchie une fois par jour quand le réseau le permet. */
    private static String list(Context c, String name, boolean fresh) throws IOException {
        File f = new File(folder(c), name);
        boolean old = !f.exists() || System.currentTimeMillis() - f.lastModified() > DAY;
        if (fresh && old) {
            try {
                String source = NetClient.get(LISTS + name);
                if (name.startsWith("dep") || name.startsWith("reg")) departments(source); else if (name.equals(Twins.FILE)) Twins.parse(source); else stories("", source); // vérifiée avant d'être gardée
                File part = new File(f.getPath() + ".part");
                Files.write(part.toPath(), source.getBytes(StandardCharsets.UTF_8));
                if (!part.renameTo(f)) throw new IOException("Écriture impossible");
                return source;
            } catch (IOException | RuntimeException e) {
                if (!f.exists()) {
                    try { return StoryBook.read(c, "bibliotheque/" + name); }
                    catch (IOException absent) { throw e instanceof IOException ? (IOException) e : new IOException("Liste illisible", e); }
                }
            }
        }
        if (f.exists()) return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        try { return StoryBook.read(c, "bibliotheque/" + name); }
        catch (IOException absent) { return ""; }
    }
    static List<Department> departments(Context c, boolean fresh) throws IOException { return departments(list(c, "departements.tsv", fresh)); }
    static List<Story> stories(Context c, String department, boolean fresh) throws IOException {
        return stories(department, list(c, department + ".tsv", fresh));
    }
    /** Histoires du pays de ces départements ; aucune si le département n'en a pas encore. */
    static List<Story> regional(Context c, java.util.Collection<String> departments) throws IOException {
        List<Story> out = new ArrayList<>();
        if (departments.isEmpty()) return out;
        for (Department d : departments(list(c, "regions.tsv", true)))
            if (departments.contains(d.code.substring(REGION.length()))) out.addAll(stories(c, d.code, true));
        return out;
    }
    /** Département du récit le plus proche : assez juste pour choisir une histoire du pays. Null si on ne sait pas. */
    static String home(List<Story> stories, double lat, double lon) {
        String best = null;
        double nearest = Double.POSITIVE_INFINITY;
        for (Story s : stories) {
            if (s.included() || regional(s.poi.id)) continue;
            double d = NarrationLogic.distance(lat, lon, s.poi.lat, s.poi.lon);
            if (d < nearest) { nearest = d; best = s.department; }
        }
        return best;
    }
    /** Récits à moins de 50 km de ce point. */
    static List<Story> around(Context c, double lat, double lon) throws IOException {
        List<Story> out = new ArrayList<>();
        for (Department d : departments(c, true)) if (d.near(lat, lon)) out.addAll(stories(c, d.code, true));
        out.removeIf(s -> NarrationLogic.distance(lat, lon, s.poi.lat, s.poi.lon) > RADIUS);
        return out;
    }

    /**
     * Télécharge tout ce qui manque à moins de 50 km, ce qui est devant d'abord. Hors du thread principal.
     * @param found reçoit la liste avant les téléchargements : chaque récit devient audible dès que sa voix arrive.
     * @param stale vrai quand la voiture s'est assez éloignée pour refaire la liste.
     * @return vrai si toutes les voix sont sur le téléphone.
     */
    static boolean prepare(Context c, double lat, double lon, double heading, Consumer<List<Story>> found, BooleanSupplier stale) throws IOException {
        List<Story> list = around(c, lat, lon);
        aheadFirst(list, lat, lon, heading);
        // Les histoires du pays où l'on roule juste après les lieux les plus proches, celles des voisins à la fin.
        String home = home(list, lat, lon);
        java.util.Set<String> codes = new java.util.LinkedHashSet<>();
        for (Story s : list) codes.add(s.department);
        try {
            List<Story> country = regional(c, codes);
            Twins.use(list(c, Twins.FILE, true));
            int at = Math.min(8, list.size());
            for (Story s : country) if (s.department.equals(REGION + home)) list.add(at++, s); else list.add(s);
        } catch (IOException ignored) { } // elles ne doivent jamais retarder les lieux
        found.accept(new ArrayList<>(list));
        return fetchAll(c, list, stale, Downloads::stories);
    }

    interface Progress { Downloads.Step at(int done, int total); }
    /** Télécharge les voix manquantes, dans l'ordre de la liste. Vrai si elles sont toutes là à la fin. */
    static boolean fetchAll(Context c, List<Story> wanted, BooleanSupplier stale, Progress progress) {
        List<Story> list = new ArrayList<>(wanted);
        list.removeIf(s -> ready(c, s));
        final int total = list.size();
        int failures = 0, done = 0;
        final Downloads.Step[] step = {null};
        try {
            for (Story s : list) {
                if (Thread.currentThread().isInterrupted() || stale.getAsBoolean()) return false;
                final int before = done;
                // La barre n'apparaît qu'une fois le serveur joint : rien ne clignote en zone blanche.
                try { fetch(c, s, () -> step[0] = progress.at(before, total)); done++; }
                catch (IOException e) { if (++failures >= 3) return false; }
            }
            return failures == 0;
        } finally { Downloads.finished(step[0]); }
    }

    /** Récits le long d'une route et autour de l'arrivée. Large, car Maps ou Waze peut choisir une route voisine. */
    static List<Story> along(Context c, List<double[]> route, double lat, double lon) throws IOException {
        List<double[]> fine = RouteGeometry.sample(route, 400), coarse = RouteGeometry.sample(route, 15_000);
        List<Story> out = new ArrayList<>();
        for (Department d : departments(c, true)) {
            boolean near = d.near(lat, lon);
            for (double[] p : coarse) if (near) break; else near = d.near(p[0], p[1]);
            if (!near) continue;
            for (Story s : stories(c, d.code, true))
                if (NarrationLogic.distance(lat, lon, s.poi.lat, s.poi.lon) <= ARRIVAL || RouteGeometry.distanceToRoute(s.poi.lat, s.poi.lon, fine) <= ROADSIDE) out.add(s);
        }
        java.util.Set<String> codes = new java.util.HashSet<>();
        for (Story s : out) codes.add(s.department);
        try { out.addAll(regional(c, codes)); } catch (IOException ignored) { }
        return out;
    }

    /** Télécharge une voix ; sans effet si elle est déjà là. Hors du thread principal. */
    static void fetch(Context c, Story s) throws IOException { fetch(c, s, () -> { }); }
    /** @param started appelé quand la voix commence vraiment à arriver. */
    private static void fetch(Context c, Story s, Runnable started) throws IOException { synchronized (DOWNLOAD) { download(c, s, started); } }
    private static void download(Context c, Story s, Runnable started) throws IOException {
        if (s.included()) { if (!ready(c,s)) throw new IOException("Enregistrement inclus illisible"); return; }
        File target = audio(c, s), part = new File(target.getPath() + ".part");
        if (ready(c, s)) return;
        HttpURLConnection h = (HttpURLConnection) new URL(VOICES + s.department + "/" + s.poi.id + ".ogg").openConnection();
        h.setConnectTimeout(10_000);
        h.setReadTimeout(20_000);
        try {
            if (h.getResponseCode() != 200) throw new IOException("Voix indisponible (HTTP " + h.getResponseCode() + ")");
            started.run();
            long expected = h.getContentLengthLong(), total = 0;
            try (InputStream in = h.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                byte[] buffer = new byte[16_384];
                int n;
                while ((n = in.read(buffer)) > 0) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Téléchargement annulé");
                    out.write(buffer, 0, n);
                    total += n;
                    if (total > 5_000_000) throw new IOException("Voix trop volumineuse");
                }
            }
            if (total < 10_000 || (expected > 0 && total != expected)) throw new IOException("Voix incomplète");
            if (!part.renameTo(target)) throw new IOException("Écriture impossible");
        } finally {
            h.disconnect();
            part.delete();
        }
        File[] old = folder(c).listFiles((d, n) -> n.startsWith(s.poi.id + "-") && !n.equals(target.getName()));
        if (old != null) for (File f : old) f.delete();
    }

    /** Phrase « où regarder », parmi celles déjà enregistrées ; liste vide sans cap connu. */
    static List<String> position(NarrationLogic.Choice choice, boolean knownHeading) {
        if (!knownHeading) return Collections.emptyList();
        double rel = choice.relativeBearing;
        boolean behind = Math.abs(rel) > 100;
        StoryCue.Mode mode = Math.abs(rel) < 25 ? StoryCue.Mode.TRAVERSE : StoryCue.Mode.COTE;
        return Collections.singletonList(StoryCue.position(mode, rel > 0, behind ? -choice.distance : choice.distance));
    }
}
