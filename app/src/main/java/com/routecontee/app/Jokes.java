package com.routecontee.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.Set;

/** Blagues du conteur, glissées au hasard entre deux récits. */
final class Jokes {
    static final String ASSET = "blagues.txt";
    static final long ID = -1;
    /** Un récit du conteur plus proche que cela passe avant la blague. */
    static final double CLEAR_ROAD = 6_000;

    /** Phrases qui annoncent une blague, puis les blagues, sous la forme exacte des enregistrements. */
    final List<String> intros, all;

    private Jokes(List<String> intros, List<String> all) {
        this.intros = Collections.unmodifiableList(intros);
        this.all = Collections.unmodifiableList(all);
    }

    /** « > annonce », « # commentaire » ou « mise en place | chute ». */
    static Jokes parse(String source) {
        List<String> intros = new ArrayList<>(), all = new ArrayList<>();
        for (String line : source.replace("\r", "").split("\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            if (line.startsWith(">")) intros.add(line.substring(1).trim());
            else all.add(line.replaceAll("\\s*\\|\\s*", " "));
        }
        return new Jokes(intros, all);
    }

    /** Seulement ce qui est enregistré. */
    Jokes recorded(Set<String> files) {
        List<String> a = new ArrayList<>(intros), b = new ArrayList<>(all);
        a.removeIf(s -> !files.contains(SimulationStories.recording(s)));
        b.removeIf(s -> !files.contains(SimulationStories.recording(s)));
        return new Jokes(a, b);
    }

    /** Au hasard parmi celles qui restent ; « told » est mis à jour et repart de zéro une fois le tour fait. */
    String pick(Set<String> told, Random random) {
        List<String> left = new ArrayList<>(all);
        left.removeIf(told::contains);
        if (left.isEmpty()) { told.clear(); left.addAll(all); }
        String joke = left.get(random.nextInt(left.size()));
        told.add(joke);
        return joke;
    }

    /**
     * Après un récit : attente avant la blague en millisecondes, ou -1 s'il n'y en aura pas cette fois.
     * Elle tombe toujours pendant la pause entre deux récits : elle n'en retarde donc aucun autre.
     */
    static long delay(boolean simulating, long gap, Random random) {
        if (random.nextInt(simulating ? 3 : 1) != 0) return -1;
        return simulating ? 0 : 5_000 + (long) (random.nextDouble() * Math.max(0, gap - 8_000));
    }
}
