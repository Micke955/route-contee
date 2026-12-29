package com.routecontee.app;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** À l'ouverture de l'application, prépare sans rien demander les récits à moins de 50 km. */
final class Nearby {
    private static final long RETRY = 20_000, WAIT_FIX = 60_000, USABLE = 6 * 3600_000L;
    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "recits-proches");
        t.setDaemon(true);
        return t;
    });
    // Tout l'état vit sur le thread principal.
    private static boolean busy, waiting;
    private static long lastFailure = -RETRY;
    private static Location done, next;
    private Nearby() { }

    static void refresh(Context activity) {
        Context c = activity.getApplicationContext();
        // Pendant une visite, le service s'en charge avec la position en direct.
        if (TourService.running || busy || SystemClock.elapsedRealtime() - lastFailure < RETRY) return;
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return;
        LocationManager manager = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        Location known = known(manager);
        if (known != null) prepare(c, known);
        if (known == null || age(known) > 10 * 60_000L) ask(c, manager);
    }
    private static long age(Location l) { return SystemClock.elapsedRealtime() - l.getElapsedRealtimeNanos() / 1_000_000L; }

    @SuppressLint("MissingPermission") // vérifiée dans refresh
    private static Location known(LocationManager manager) {
        Location best = null;
        for (String provider : manager.getAllProviders()) {
            try {
                Location l = manager.getLastKnownLocation(provider);
                if (l != null && age(l) < USABLE && (best == null || age(l) < age(best))) best = l;
            } catch (SecurityException | IllegalArgumentException ignored) { }
        }
        return best;
    }

    /** Une seule position, réseau ou GPS, puis on n'écoute plus. */
    @SuppressLint("MissingPermission")
    private static void ask(Context c, LocationManager manager) {
        if (waiting) return;
        Handler main = new Handler(Looper.getMainLooper());
        LocationListener[] listener = new LocationListener[1];
        Runnable stop = () -> { waiting = false; manager.removeUpdates(listener[0]); };
        listener[0] = new LocationListener() {
            @Override public void onLocationChanged(Location l) { main.removeCallbacks(stop); stop.run(); prepare(c, l); }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
        };
        for (String provider : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER}) {
            try {
                if (manager.isProviderEnabled(provider)) {
                    manager.requestLocationUpdates(provider, 1000L, 0f, listener[0], Looper.getMainLooper());
                    waiting = true;
                }
            } catch (SecurityException | IllegalArgumentException ignored) { } // position approximative ou fournisseur absent
        }
        if (waiting) main.postDelayed(stop, WAIT_FIX);
    }

    /** Position assez récente pour calculer une route ; null si elle reste introuvable. Thread principal. */
    @SuppressLint("MissingPermission")
    static void locate(Context activity, java.util.function.Consumer<Location> found) {
        Context c = activity.getApplicationContext();
        if (c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) { found.accept(null); return; }
        LocationManager manager = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        Location known = known(manager);
        if (known != null && age(known) < 5 * 60_000L) { found.accept(known); return; }
        Handler main = new Handler(Looper.getMainLooper());
        LocationListener[] listener = new LocationListener[1];
        Runnable late = () -> { manager.removeUpdates(listener[0]); found.accept(known); };
        listener[0] = new LocationListener() {
            private boolean done;
            @Override public void onLocationChanged(Location l) {
                if (done) return;
                done = true;
                main.removeCallbacks(late); manager.removeUpdates(this); found.accept(l);
            }
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
            @Override public void onProviderEnabled(String provider) { }
            @Override public void onProviderDisabled(String provider) { }
        };
        for (String provider : new String[]{LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER}) {
            try { if (manager.isProviderEnabled(provider)) manager.requestLocationUpdates(provider, 1000L, 0f, listener[0], Looper.getMainLooper()); }
            catch (SecurityException | IllegalArgumentException ignored) { }
        }
        main.postDelayed(late, 20_000);
    }

    private static void prepare(Context c, Location at) {
        if (busy) { next = at; return; } // position plus fraîche : traitée juste après
        if (TourService.running || (done != null && done.distanceTo(at) < Library.STEP)) return;
        busy = true;
        WORKER.execute(() -> {
            boolean complete = false;
            try { complete = Library.prepare(c, at.getLatitude(), at.getLongitude(), Double.NaN, l -> { }, () -> TourService.running); }
            catch (IOException ignored) { } // sans réseau : nouvel essai au prochain passage par l'accueil
            final boolean ok = complete;
            new Handler(Looper.getMainLooper()).post(() -> {
                busy = false;
                if (ok) done = at; else lastFailure = SystemClock.elapsedRealtime();
                Location newer = next;
                next = null;
                if (ok && newer != null) prepare(c, newer);
            });
        });
    }
}
