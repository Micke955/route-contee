package com.routecontee.app;

import java.util.ArrayList;
import java.util.List;

/** Annonce lue avant un récit : où regarder, puis quel lieu. Chaque phrase a son enregistrement. */
public final class StoryCue {
    /** Où se trouve le lieu par rapport à la route. */
    public enum Mode {
        /** À droite ou à gauche, selon le sens du trajet. */ COTE,
        /** La route traverse le lieu. */ TRAVERSE,
        /** La phrase se suffit à elle-même. */ LIBRE
    }

    private static final String[] NUMBERS = {"", "un kilomètre", "deux kilomètres", "trois kilomètres", "quatre kilomètres"};
    private static final double NEAR = 600;

    public final Mode mode;
    public final String place;

    public StoryCue(Mode mode, String place) { this.mode = mode; this.place = place; }

    /**
     * @param right lieu à droite dans le sens de marche
     * @param ahead mètres de route avant le lieu, négatif s'il est dépassé
     */
    public List<String> sentences(boolean right, double ahead) {
        List<String> out = new ArrayList<>();
        if (mode != Mode.LIBRE) out.add(position(mode, right, ahead));
        out.add(place);
        return out;
    }

    static String position(Mode mode, boolean right, double ahead) {
        boolean near = Math.abs(ahead) < NEAR;
        String distance = "dans environ " + NUMBERS[(int) Math.max(1, Math.min(4, Math.round(ahead / 1000)))] + ".";
        if (mode == Mode.TRAVERSE) return near ? "Nous y sommes, tout autour de vous." : ahead < 0 ? "Nous venons d'y passer." : "Droit devant, " + distance;
        String side = right ? "droite" : "gauche";
        if (near) return "C'est par ici, sur votre " + side + ".";
        return ahead < 0 ? "Derrière vous, sur la " + side + "." : "Sur votre " + side + ", " + distance;
    }

    /** Annonces d'une histoire du pays, à écouter n'importe où dans le département. */
    static final String[] REGION = {"Et maintenant, une histoire du pays.", "La route est calme. Écoutez donc cette histoire du pays."};
    private static final String[] AFAR = {"à quelques kilomètres", "à sept kilomètres environ", "à une dizaine de kilomètres",
            "à une douzaine de kilomètres", "à une quinzaine de kilomètres"};
    /** Annonce d'un lieu à l'écart de la route : on ne le verra sans doute pas. */
    static String afar(double relativeBearing, double meters) {
        String side = Math.abs(relativeBearing) < 25 ? "droit devant vous" : relativeBearing > 0 ? "sur votre droite" : "sur votre gauche";
        return "Plus loin, " + side + ", " + AFAR[meters < 5_500 ? 0 : meters < 8_500 ? 1 : meters < 11_000 ? 2 : meters < 13_500 ? 3 : 4] + ".";
    }

    /** Où regarder, pour l'écran de conduite. */
    public static final class Where {
        /** Texte court, lisible d'un coup d'œil. */
        public final String label;
        /** Flèche : -1 à gauche, 1 à droite, 2 droit devant, 0 aucune. */
        public final int arrow;
        Where(String label, int arrow) { this.label = label; this.arrow = arrow; }
    }

    static Where where(Mode mode, boolean right, double ahead) {
        boolean near = Math.abs(ahead) < NEAR;
        if (mode == Mode.LIBRE || (mode == Mode.TRAVERSE && near)) return new Where("Autour de vous", 0);
        String side = right ? "droite" : "gauche";
        if (ahead < 0 && !near) return new Where(mode == Mode.TRAVERSE ? "Derrière vous" : "Derrière vous, à " + side, 0);
        String distance = near ? "" : " · " + Math.max(1, Math.round(ahead / 1000)) + " km";
        return mode == Mode.TRAVERSE ? new Where("Droit devant" + distance, 2) : new Where("À " + side + distance, right ? 1 : -1);
    }

    /** Indication uniquement géographique : aucun itinéraire préétabli. */
    static Where around(NarrationLogic.Poi p, Mode mode, double lat, double lon, double heading) {
        double d = NarrationLogic.distance(lat, lon, p.lat, p.lon);
        if (mode == Mode.LIBRE || (Double.isNaN(heading) && d < 1200)) return where(Mode.LIBRE, false, 0);
        if (Double.isNaN(heading)) return null;
        double rel = NarrationLogic.angleDiff(NarrationLogic.bearing(lat, lon, p.lat, p.lon), heading);
        if (Math.abs(rel) < 25) mode = Mode.TRAVERSE;
        return where(mode, rel > 0, Math.abs(rel) > 100 ? -d : d);
    }

    /** Toutes les phrases de position possibles : chacune doit être enregistrée (les phrases de deux mots sortent muettes). */
    static List<String> allPositions() {
        List<String> out = new ArrayList<>();
        for (Mode m : new Mode[]{Mode.COTE, Mode.TRAVERSE})
            for (boolean right : new boolean[]{true, false})
                for (int km = -1; km <= 4; km++) {
                    String s = position(m, right, km * 1000);
                    if (!out.contains(s)) out.add(s);
                }
        return out;
    }
}
