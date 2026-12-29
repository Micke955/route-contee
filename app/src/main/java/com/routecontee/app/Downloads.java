package com.routecontee.app;

import android.content.Context;
import java.io.File;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Le téléchargement en cours, quel que soit l'écran : récits des environs, trajet ou modèle Qwen. */
final class Downloads {
    static final class Step {
        final String label, detail;
        final float part; // de 0 à 1
        Step(String label, String detail, double part) {
            this.label = label; this.detail = detail;
            this.part = (float) Math.max(0, Math.min(1, part));
        }
    }
    private static final AtomicReference<Step> STORIES = new AtomicReference<>(), ROUTE = new AtomicReference<>();
    private static final Pattern COUNT = Pattern.compile("(\\d+) / (\\d+)");
    private Downloads() { }

    static Step stories(int done, int total) {
        Step s = new Step("Récits des environs", done + " / " + total, total == 0 ? 1 : done / (double) total);
        STORIES.set(s);
        return s;
    }
    static Step route(int done, int total) {
        Step s = new Step("Récits de la route", done + " / " + total, total == 0 ? 1 : done / (double) total);
        ROUTE.set(s);
        return s;
    }
    /** N'efface que sa propre étape : l'accueil et la visite peuvent se passer le relais. */
    static void finished(Step mine) { if (mine != null && !STORIES.compareAndSet(mine, null)) ROUTE.compareAndSet(mine, null); }

    static Step trip(String status) {
        Matcher m = COUNT.matcher(status);
        if (!m.find()) return new Step("Préparation du trajet", "", 0);
        double total = Double.parseDouble(m.group(2));
        return new Step("Préparation du trajet", m.group(), total == 0 ? 0 : Double.parseDouble(m.group(1)) / total);
    }
    static Step model(long done, long total) {
        return new Step(done >= total ? "Vérification du modèle Qwen" : "Modèle Qwen", done / 1_000_000 + " / " + total / 1_000_000 + " Mo", done / (double) total);
    }

    /** Null quand rien ne se télécharge. */
    static Step current(Context c) {
        Step s = ROUTE.get();
        if (s == null) s = STORIES.get();
        if (s != null) return s;
        if (PrepareService.running) return trip(PrepareService.status);
        // Le modèle est téléchargé dans un autre processus : on suit la taille des fichiers.
        if (QwenFiles.modelsReady(c) || !QwenFiles.running(c)) return null;
        String[] names = {QwenFiles.TALKER, QwenFiles.CODEC};
        long done = 0, total = 0;
        for (int i = 0; i < names.length; i++) {
            long whole = new File(QwenFiles.models(c), names[i]).length();
            done += whole > 0 ? whole : new File(QwenFiles.models(c), names[i] + ".part").length();
            total += QwenFiles.SIZES[i];
        }
        return model(done, total);
    }
}
