package com.routecontee.app;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Une même histoire existe parfois deux fois : écrite pour le lieu, et en version courte pour tout le département.
 * Qui a entendu l'une n'entendra pas l'autre. Liste « jumeaux.tsv » : deux numéros par ligne.
 */
final class Twins {
    static final String FILE = "jumeaux.tsv";
    private static volatile Map<Long, List<Long>> pairs = Collections.emptyMap();
    private Twins() { }

    static Map<Long, List<Long>> parse(String source) {
        Map<Long, List<Long>> out = new HashMap<>();
        for (String l : source.split("\n")) {
            if (l.trim().isEmpty()) continue;
            String[] p = l.trim().split("\t");
            long a = Long.parseLong(p[0]), b = Long.parseLong(p[1]);
            out.computeIfAbsent(a, k -> new ArrayList<>()).add(b);
            out.computeIfAbsent(b, k -> new ArrayList<>()).add(a);
        }
        return out;
    }
    static void use(String source) { pairs = parse(source); }
    static List<Long> of(long id) { return pairs.getOrDefault(id, Collections.emptyList()); }
}
