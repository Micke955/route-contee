package com.routecontee.app;

import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Locale;
import java.util.Set;

/**
 * Logique pure (sans dépendance Android) : filtrage, nettoyage du texte,
 * géométrie et choix du prochain récit. Entièrement couverte par les tests unitaires.
 */
public final class NarrationLogic {

    private NarrationLogic() { }

    /** Lieu candidat issu de Wikipédia. */
    public static final class Poi {
        public long id;
        public String title;
        public double lat;
        public double lon;
        public String text;
        public int length;

        public Poi() { }

        /** Durée du récit enregistré, en secondes ; 0 si elle est inconnue. */
        int seconds;
        public Poi(long id, String title, double lat, double lon, String text, int length) { this(id, title, lat, lon, text, length, 0); }
        Poi(long id, String title, double lat, double lon, String text, int length, int seconds) {
            this.seconds = seconds;
            this.id = id;
            this.title = title;
            this.lat = lat;
            this.lon = lon;
            this.text = text;
            this.length = length;
        }
    }

    /** Résultat du choix : le lieu, sa distance (m) et son angle relatif au cap (°, + = droite). */
    public static final class Choice {
        public final Poi poi;
        public final double distance;
        public final double relativeBearing;

        Choice(Poi poi, double distance, double relativeBearing) {
            this.poi = poi;
            this.distance = distance;
            this.relativeBearing = relativeBearing;
        }
    }

    /** Anticipation visée : environ 75 secondes avant le lieu. */
    public static final double ANTICIPATION_SECONDS = 75;
    public static final double MIN_TRIGGER = 1_200;
    public static final double MAX_TRIGGER = 4_000;
    /** Article plus court que ça : lieu probablement peu notable (indice imparfait). */
    public static final int MIN_ARTICLE_LENGTH = 3_000;
    public static final int MAX_SPOKEN_CHARS = 700;

    private static final String[] BORING_PREFIXES = {
            "gare d", "gare de ", "halte ", "liste ", "collège", "lycée", "école", "groupe scolaire",
            "université", "échangeur", "aire d", "autoroute", "route nationale",
            "route départementale", "ligne d", "station ", "canton d", "arrondissement d",
            "élection", "stade ", "hôpital", "centre hospitalier", "clinique", "centre commercial",
            "zone ", "communauté de communes", "communauté d'agglomération", "circonscription",
            "bureau de poste", "rue ", "avenue ", "boulevard ", "place ", "impasse ", "quai ",
            "rond-point", "parking", "aéroport", "aérodrome", "base aérienne", "piscine",
            "gymnase", "salle ", "parc des expositions", "usine ", "centrale ", "poste-source",
            "pont routier", "viaduc de l'a", "tunnel de l'a", "liste des"
    };

    private static final String[] BORING_CONTAINS = {
            "(métro", "(tramway", "(rer", "(sncf", "(transilien", "(gare)", "(club", "(football",
            "(rugby", "(entreprise", "(société"
    };

    public static boolean isBoring(String title) {
        if (title == null || title.isEmpty()) return true;
        String t = title.toLowerCase(Locale.FRENCH);
        for (String p : BORING_PREFIXES) if (t.startsWith(p)) return true;
        for (String c : BORING_CONTAINS) if (t.contains(c)) return true;
        return false;
    }

    public static boolean isAcceptable(String title, int articleLength, String extract) {
        return !isBoring(title)
                && articleLength >= MIN_ARTICLE_LENGTH
                && extract != null
                && clean(extract).length() >= 80;
    }

    /** Rend le texte Wikipédia agréable à écouter. */
    public static String clean(String s) {
        if (s == null) return "";
        String t = s;
        String prev;
        do { // parenthèses imbriquées : prononciation, dates, etc.
            prev = t;
            t = t.replaceAll("\\([^()]*\\)", "");
        } while (!t.equals(prev));
        t = t.replaceAll("\\[[^\\]]*\\]", "");   // références [1], [réf. nécessaire]
        t = t.replaceAll("[()\\[\\]]", "");      // parenthèses orphelines
        t = t.replaceAll("\\s+", " ").replaceAll(" +([,.])", "$1").trim();
        return truncateAtSentence(t, MAX_SPOKEN_CHARS);
    }

    /** Abréviations toujours suivies de la suite de la phrase : « M. Dupont », « av. J.-C. ». */
    private static final Set<String> ABBREVIATIONS = new HashSet<>(Arrays.asList(
            "M", "MM", "Mr", "Mme", "Mlle", "Me", "Mgr", "Dr", "Pr", "St", "Ste", "Cie", "Ch", "Th", "Ph",
            "av", "apr", "env", "cf", "p", "pp", "vol", "éd", "ex", "art", "chap", "fig", "n", "no", "dép"));
    /** Abréviations qui peuvent aussi terminer une phrase : la majuscule suivante tranche. */
    private static final Set<String> AMBIGUOUS = new HashSet<>(Arrays.asList(
            "J.-C", "etc", "s", "hab", "al"));

    /** Vrai si le caractère `i` termine une phrase, et non une abréviation ou une initiale. */
    public static boolean isSentenceEnd(String t, int i) {
        char c = t.charAt(i);
        if (c != '.' && c != '!' && c != '?') return false;
        if (i + 1 >= t.length()) return true;
        if (!Character.isWhitespace(t.charAt(i + 1))) return false;
        if (c != '.') return true;
        int start = i;
        while (start > 0 && !Character.isWhitespace(t.charAt(start - 1))
                && "'’«\"(".indexOf(t.charAt(start - 1)) < 0) start--;
        String word = t.substring(start, i);
        if (AMBIGUOUS.contains(word)) {
            int next = i + 1;
            while (next < t.length() && !Character.isLetterOrDigit(t.charAt(next))) next++;
            return next >= t.length() || Character.isUpperCase(t.charAt(next));
        }
        // Initiales : « V. Hugo », « J.-B. Colbert ».
        return !ABBREVIATIONS.contains(word) && !word.matches("\\p{Lu}(\\.-?\\p{Lu})*");
    }

    /** Coupe à la dernière fin de phrase avant `max` caractères. */
    public static String truncateAtSentence(String t, int max) {
        if (max <= 0 || t == null || t.isEmpty()) return "";
        int limit = Math.min(max, t.length());
        for (int i = limit - 1; i >= 0; i--) {
            if (isSentenceEnd(t, i)) {
                return t.substring(0, i + 1).trim();
            }
        }
        return ""; // pas de phrase complète : ne pas inventer une fin
    }

    /** Reprise après une pause : on recule un peu pour retrouver le fil. */
    public static int rewind(int positionMs) { return Math.max(0, positionMs - 2_000); }

    /** Texte à relire après une interruption au caractère `at` : depuis le début de la phrase en cours. */
    public static String resumeText(String text, int at) {
        for (int i = Math.min(at, text.length()) - 1; i > 0; i--)
            if (Character.isWhitespace(text.charAt(i)) && isSentenceEnd(text, i - 1)) return text.substring(i).trim();
        return text;
    }

    /** Différence d'angle ramenée dans [-180, 180) (positif = à droite). */
    public static double angleDiff(double a, double b) {
        double d = ((a - b) % 360 + 540) % 360 - 180;
        return d;
    }

    public static double distance(double lat1, double lon1, double lat2, double lon2) {
        double R = 6_371_000;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * R * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    /** Cap initial de 1 vers 2, en degrés [0, 360). */
    public static double bearing(double lat1, double lon1, double lat2, double lon2) {
        double p1 = Math.toRadians(lat1);
        double p2 = Math.toRadians(lat2);
        double dl = Math.toRadians(lon2 - lon1);
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        return (Math.toDegrees(Math.atan2(y, x)) + 360) % 360;
    }

    /** Point situé à `dist` mètres dans la direction `bearingDeg`. */
    public static double[] project(double lat, double lon, double bearingDeg, double dist) {
        double R = 6_371_000;
        double br = Math.toRadians(bearingDeg);
        double la1 = Math.toRadians(lat);
        double lo1 = Math.toRadians(lon);
        double ad = dist / R;
        double la2 = Math.asin(Math.sin(la1) * Math.cos(ad) + Math.cos(la1) * Math.sin(ad) * Math.cos(br));
        double lo2 = lo1 + Math.atan2(Math.sin(br) * Math.sin(ad) * Math.cos(la1),
                Math.cos(ad) - Math.sin(la1) * Math.sin(la2));
        return new double[]{Math.toDegrees(la2), Math.toDegrees(lo2)};
    }

    /** Distance de déclenchement selon la vitesse (m/s), bornée entre 1,2 et 4 km. */
    public static double triggerDistance(double speedMs) {
        if (Double.isNaN(speedMs) || speedMs < 0) speedMs = 0;
        return Math.max(MIN_TRIGGER, Math.min(MAX_TRIGGER, speedMs * ANTICIPATION_SECONDS));
    }

    /** Un long récit part plus tôt, pour finir à peu près en arrivant ; jamais au-delà de 4,5 km. */
    static double trigger(Poi p, double speedMs) {
        double early = speedMs > 0 && p.seconds > 0 ? Math.min(4_500, speedMs * (p.seconds + 8)) : 0; // 8 s : musique et position
        return Math.max(triggerDistance(speedMs), early);
    }

    /** Secondes avant que ce lieu soit à portée ; 0 s'il l'est déjà, NaN à l'arrêt, infini s'il n'est pas sur le chemin. */
    static double secondsTo(Poi p, double lat, double lon, double heading, double speedMs) {
        double d = distance(lat, lon, p.lat, p.lon), trigger = trigger(p, speedMs);
        if (d <= trigger && (Double.isNaN(heading) || Math.abs(angleDiff(bearing(lat, lon, p.lat, p.lon), heading)) < 100)) return 0;
        if (Double.isNaN(heading) || !(speedMs > 2)) return Double.NaN;
        double rel = Math.toRadians(angleDiff(bearing(lat, lon, p.lat, p.lon), heading));
        double forward = d * Math.cos(rel), side = Math.abs(d * Math.sin(rel));
        // Trop sur le côté : le moindre virage changerait tout, on ne promet rien.
        if (forward <= 0 || side >= trigger * .7) return Double.POSITIVE_INFINITY;
        return Math.max(0, forward - Math.sqrt(trigger * trigger - side * side)) / speedMs;
    }

    /**
     * Choisit le prochain lieu à raconter et retire de la collection ceux déjà dépassés.
     * @param heading cap en degrés, ou NaN s'il est inconnu (à l'arrêt).
     * @return le choix, ou null si rien n'est à portée.
     */
    public static Choice choose(Collection<Poi> candidates, double lat, double lon,
                                double heading, double speedMs) {
        boolean knownHeading = !Double.isNaN(heading);
        Choice best = null;
        double bestScore = 0;

        Iterator<Poi> it = candidates.iterator();
        while (it.hasNext()) {
            Poi p = it.next();
            double d = distance(lat, lon, p.lat, p.lon);
            double rel = knownHeading ? angleDiff(bearing(lat, lon, p.lat, p.lon), heading) : 0;
            boolean ahead = !knownHeading || Math.abs(rel) < 100;

            if (!ahead && d > 3_000) {      // déjà dépassé : annonce périmée
                it.remove();
                continue;
            }
            if (d > trigger(p, speedMs)) continue;          // trop loin pour l'instant
            if (!ahead && d > 1_500) continue;  // derrière : seulement s'il est tout proche

            // Importance (longueur d'article, plafonnée) pondérée par la proximité.
            double score = Math.min(p.length, 60_000) / (1.0 + d / 1000.0);
            if (score > bestScore) {
                bestScore = score;
                best = new Choice(p, d, rel);
            }
        }
        return best;
    }

    /** « Sur votre droite, à environ 3 kilomètres : Senlis. » */
    public static String intro(Choice c, boolean knownHeading) {
        String name = c.poi.title.replaceAll("\\s*\\(.*\\)$", ""); // « Senlis (Oise) » → « Senlis »
        if (!knownHeading || c.distance < 700) return "Tout près d'ici : " + name + ".";
        String side;
        if (Math.abs(c.relativeBearing) < 25) side = "Droit devant";
        else if (c.relativeBearing > 0) side = "Sur votre droite";
        else side = "Sur votre gauche";
        long km = Math.round(c.distance / 1000.0);
        String dist = km <= 1 ? "à environ un kilomètre" : "à environ " + km + " kilomètres";
        return side + ", " + dist + " : " + name + ".";
    }
    /** Minimum silence after a completed/interrupted narration; choice 0 preserves v0.4. */
    public static long pauseMillis(int choice) {
        switch(choice) {case 1:return 60000;case 2:return 180000;default:return 15000;}
    }
}
