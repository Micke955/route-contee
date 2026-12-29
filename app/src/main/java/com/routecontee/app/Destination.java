package com.routecontee.app;

import android.content.Context;
import android.location.Location;
import android.os.SystemClock;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import org.json.JSONArray;
import org.json.JSONObject;

/** Destination choisie : durée estimée et récits du conteur emportés d'avance, sur la route et autour de l'arrivée. */
final class Destination {
    static final double ARRIVED = 250;
    private static final double OFF_ROUTE = 3_000;
    private static final long RETRY = 30_000, REROUTE = 120_000, KEPT = 24 * 3600_000L;

    static final class Goal {
        final long id; // heure du choix
        final String name;
        final double lat, lon;
        final RoutePath path; // null tant que la route n'est pas calculée
        final int stories;    // -1 tant que la liste n'est pas prête
        final boolean ready;  // toutes les voix sont sur le téléphone
        Goal(long id, String name, double lat, double lon, RoutePath path, int stories, boolean ready) {
            this.id = id; this.name = name; this.lat = lat; this.lon = lon; this.path = path; this.stories = stories; this.ready = ready;
        }
    }
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "destination");
        t.setDaemon(true);
        return t;
    });
    private static boolean loaded, busy;
    private static long busyId, retryAt, routedAt = -REROUTE;
    private static volatile Goal goal;
    private Destination() { }

    private static AtomicFile file(Context c) { return new AtomicFile(new File(c.getFilesDir(), "destination.json")); }

    static synchronized Goal get(Context c) {
        if (!loaded) {
            loaded = true;
            try {
                JSONObject o = new JSONObject(new String(file(c).readFully(), StandardCharsets.UTF_8));
                RoutePath path = o.has("lat[]") ? new RoutePath(numbers(o, "lat[]"), numbers(o, "lon[]"), numbers(o, "meters[]"), numbers(o, "seconds[]")) : null;
                goal = new Goal(o.getLong("id"), o.getString("name"), o.getDouble("lat"), o.getDouble("lon"), path, -1, false);
            } catch (Exception absent) { goal = null; }
        }
        // Une destination de la veille n'a plus de sens.
        if (goal != null && System.currentTimeMillis() - goal.id > KEPT) clear(c);
        return goal;
    }
    static synchronized void set(Context c, String name, double lat, double lon) {
        loaded = true;
        goal = new Goal(System.currentTimeMillis(), name, lat, lon, null, -1, false);
        retryAt = 0; routedAt = -REROUTE;
        save(c, goal);
    }
    static synchronized void clear(Context c) { loaded = true; goal = null; file(c).delete(); }

    /** Vrai si la mise à jour vaut encore pour la destination affichée. */
    private static synchronized boolean update(Context c, Goal next, boolean persist) {
        if (goal == null || goal.id != next.id) return false;
        goal = next;
        if (persist) save(c, next);
        return true;
    }
    private static double[] numbers(JSONObject o, String key) throws Exception {
        JSONArray a = o.getJSONArray(key);
        double[] out = new double[a.length()];
        for (int i = 0; i < out.length; i++) out[i] = a.getDouble(i);
        return out;
    }
    private static void put(JSONObject o, String key, double[] values, double scale) throws Exception {
        JSONArray a = new JSONArray();
        for (double v : values) a.put(Math.round(v * scale) / scale);
        o.put(key, a);
    }
    private static void save(Context c, Goal g) {
        AtomicFile target = file(c);
        FileOutputStream out = null;
        try {
            JSONObject o = new JSONObject().put("id", g.id).put("name", g.name).put("lat", g.lat).put("lon", g.lon);
            if (g.path != null) {
                put(o, "lat[]", g.path.lat, 1e6); put(o, "lon[]", g.path.lon, 1e6);
                put(o, "meters[]", g.path.meters, 1); put(o, "seconds[]", g.path.seconds, 10);
            }
            out = target.startWrite();
            out.write(o.toString().getBytes(StandardCharsets.UTF_8));
            target.finishWrite(out);
        } catch (Exception e) { if (out != null) target.failWrite(out); } // la destination reste en mémoire
    }

    /** À appeler avec la position : calcule la route puis télécharge ce qui manque. Sans effet quand tout est prêt. */
    static void refresh(Context context, Location at) {
        final Context c = context.getApplicationContext();
        final Goal g = get(c);
        final long now = SystemClock.elapsedRealtime();
        if (g == null) return;
        final boolean route;
        synchronized (Destination.class) {
            if (busy && busyId == g.id) return;
            route = at != null && now - routedAt >= REROUTE
                    && (g.path == null || g.path.from(at.getLatitude(), at.getLongitude()).away > OFF_ROUTE);
            if (!route && (g.ready || now < retryAt)) return;
            if (route && now < retryAt) return;
            busy = true; busyId = g.id;
            if (route) routedAt = now;
        }
        WORKER.execute(() -> {
            boolean ok = false;
            try { ok = work(c, g, route ? at : null); }
            catch (IOException | RuntimeException ignored) { } // sans réseau : nouvel essai plus tard
            finally {
                synchronized (Destination.class) {
                    if (busyId == g.id) { busy = false; if (!ok) retryAt = SystemClock.elapsedRealtime() + RETRY; }
                    if (!ok && route && goal != null && goal.id == g.id && goal.path == g.path) routedAt = -REROUTE;
                }
            }
        });
    }

    private static boolean work(Context c, Goal start, Location from) throws IOException {
        BooleanSupplier stale = () -> { Goal now = goal; return now == null || now.id != start.id; };
        if (stale.getAsBoolean()) return true;
        Goal g = start;
        boolean routed = from == null ? g.path != null : false;
        if (from != null) try {
            g = new Goal(g.id, g.name, g.lat, g.lon, route(from.getLatitude(), from.getLongitude(), g.lat, g.lon), -1, false);
            if (!update(c, g, true)) return true;
            routed = true;
        } catch (IOException e) { if (Thread.currentThread().isInterrupted()) throw e; } // au moins les récits de l'arrivée
        List<double[]> points = g.path != null ? g.path.points() : Collections.singletonList(new double[]{g.lat, g.lon});
        List<Library.Story> list = Library.along(c, points, g.lat, g.lon);
        if (g.path != null) {
            final RoutePath path = g.path;
            java.util.Map<Library.Story, Double> left = new java.util.HashMap<>();
            for (Library.Story s : list) left.put(s, path.from(s.poi.lat, s.poi.lon).meters);
            list.sort((a, b) -> Double.compare(left.get(b), left.get(a))); // dans l'ordre du voyage
        }
        g = new Goal(g.id, g.name, g.lat, g.lon, g.path, list.size(), false);
        if (!update(c, g, false)) return true;
        boolean all = Library.fetchAll(c, list, stale, Downloads::route);
        if (stale.getAsBoolean()) return true;
        if (all && routed) update(c, new Goal(g.id, g.name, g.lat, g.lon, g.path, g.stories, true), false);
        return all && routed;
    }

    private static RoutePath route(double aLat, double aLon, double bLat, double bLon) throws IOException {
        List<double[]> ends = new ArrayList<>();
        ends.add(new double[]{aLat, aLon});
        ends.add(new double[]{bLat, bLon});
        try {
            JSONObject o = new JSONObject(NetClient.get(TripDownloader.ROUTER + RouteGeometry.routeCoordinates(ends)
                    + "?overview=full&geometries=geojson&steps=false&annotations=duration"));
            if (!"Ok".equals(o.optString("code"))) throw new IOException("Aucun itinéraire routier trouvé");
            JSONObject r = o.getJSONArray("routes").getJSONObject(0);
            JSONArray line = r.getJSONObject("geometry").getJSONArray("coordinates");
            List<double[]> points = new ArrayList<>();
            for (int i = 0; i < line.length(); i++) points.add(new double[]{line.getJSONArray(i).getDouble(1), line.getJSONArray(i).getDouble(0)});
            JSONObject detail = r.getJSONArray("legs").getJSONObject(0).optJSONObject("annotation");
            return RoutePath.of(points, detail == null ? null : numbers(detail, "duration"), r.getDouble("distance"), r.getDouble("duration"));
        } catch (IOException e) { throw e; }
        catch (Exception e) { throw new IOException("Itinéraire illisible", e); }
    }

    /** « 29 min · 37 km · 12:45 », ou null si la route ou la position manque. */
    static String label(Goal g, double[] car) {
        if (g == null || g.path == null || car == null) return null;
        RoutePath.Left left = g.path.from(car[0], car[1]);
        return RoutePath.duration(left.seconds) + " · " + RoutePath.distance(left.meters) + " · "
                + new SimpleDateFormat("HH:mm", Locale.FRANCE).format(new Date(System.currentTimeMillis() + Math.round(left.seconds * 1000)));
    }
    static boolean arrived(Goal g, Location at) {
        return NarrationLogic.distance(at.getLatitude(), at.getLongitude(), g.lat, g.lon) < ARRIVED;
    }
}
