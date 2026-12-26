package com.routecontee.app;

import android.content.Context;
import android.os.Build;
import android.os.PowerManager;

/**
 * Laisse le téléphone refroidir entre deux calculs Qwen, puis autorise la reprise.
 * Tiède : une respiration après chaque calcul. Trop chaud : attente, puis reprise deux minutes après être redescendu.
 * Jamais d'arrêt définitif.
 */
final class QwenCooling {
    /** Valeurs de PowerManager.THERMAL_STATUS_*, stables depuis Android 10. */
    static final int MODERATE = 2, SEVERE = 3, CRITICAL = 4;
    static final long REST = 120_000, BREATH = 45_000;
    private boolean resting;
    private long restUntil;

    /** Vrai s'il faut attendre avant le prochain calcul. */
    boolean rest(int status, long now) {
        if (status >= SEVERE) { resting = true; restUntil = now + REST; }
        else if (resting && now >= restUntil) resting = false;
        return resting;
    }
    /** Après un calcul : courte respiration si le téléphone est déjà tiède. */
    void breathe(int status, long now) { if (status == MODERATE) pause(now, BREATH); }
    /** Repos demandé pour une autre raison : mémoire pleine, calcul interrompu. */
    void pause(long now, long duration) { resting = true; restUntil = Math.max(restUntil, now + duration); }
    boolean resting() { return resting; }

    static int status(Context c) {
        return Build.VERSION.SDK_INT < 29 ? 0 : ((PowerManager) c.getSystemService(Context.POWER_SERVICE)).getCurrentThermalStatus();
    }
}
