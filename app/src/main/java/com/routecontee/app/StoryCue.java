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
