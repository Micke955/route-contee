package com.routecontee.app;

/** Compte à rebours avant le prochain récit : descend seconde par seconde, sans sauter à chaque point GPS. */
final class Countdown {
    /** Prochain récit attendu. */
    static final class Next {
        final NarrationLogic.Poi poi;
        /** Secondes estimées avant la lecture ; NaN à l'arrêt ou sans GPS. */
        final double seconds;
        /** La voix de ce lieu est encore en préparation. */
        final boolean preparing;
        Next(NarrationLogic.Poi poi, double seconds, boolean preparing) { this.poi = poi; this.seconds = seconds; this.preparing = preparing; }
        /** Le plus tôt des deux ; un temps inconnu passe après. */
        static Next sooner(Next a, Next b) {
            if (a == null || b == null) return a == null ? b : a;
            return Double.isNaN(a.seconds) || b.seconds < a.seconds ? b : a;
        }
    }

    private long id, dueAt;

    /** Texte à afficher à l'instant donné (en millisecondes) ; vide si l'attente n'est pas prévisible. */
    String show(Next next, long now) {
        if (next == null || Double.isNaN(next.seconds)) { id = 0; return ""; }
        long estimate = now + Math.round(next.seconds * 1000);
        long left = dueAt - now;
        // On ne corrige que si l'estimation a vraiment changé : freinage, bouchon, calcul plus long.
        if (id != next.poi.id || Math.abs(estimate - dueAt) > Math.max(10_000, left / 8)) { id = next.poi.id; dueAt = estimate; }
        long seconds = (dueAt - now + 500) / 1000;
        if (seconds <= 3) return "Dans un instant";
        if (seconds >= 3600) return "Plus d’une heure";
        return seconds / 60 + ":" + (seconds % 60 < 10 ? "0" : "") + seconds % 60;
    }
}
