package com.routecontee.app;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Récits originaux de la simulation, embarqués dans l'application et lus dans l'ordre du fichier. */
public final class SimulationStories {
    public static final String ASSET = "recits-morillon-sainte-hermine.txt";
    /** Hors de la plage des identifiants Wikipédia. */
    static final long FIRST_ID = 9_100_000_000L;
    private SimulationStories() { }

    /** Dossier des voix enregistrées dans les assets. */
    public static final String RECORDINGS = "voix";

    /** Nom lié au texte : un récit modifié ne peut pas être lu avec son ancien enregistrement. */
    public static String recording(String text) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder name = new StringBuilder();
            for (int i = 0; i < 8; i++) name.append(String.format(Locale.ROOT, "%02x", hash[i] & 255));
            return name.append(".ogg").toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Historique séparé : écouter la simulation ne supprime pas les récits du vrai trajet. */
    public static long visitId(long id) { return id + 10_000_000_000L; }

    public static boolean isStory(long id) { return id >= FIRST_ID; }

    /** Annonces « où regarder », par identifiant de récit. */
    public static Map<Long, StoryCue> cues(String source) {
        Map<Long, StoryCue> out = new HashMap<>();
        for (String line : source.replace("\r", "").split("\n")) {
            if (!line.startsWith("## ")) continue;
            String[] head = line.substring(3).split("\\|");
            out.put(id(head[0].trim()), new StoryCue(StoryCue.Mode.valueOf(head[3].trim().toUpperCase(Locale.ROOT)), head[4].trim()));
        }
        return out;
    }

    /** Identifiant lié au titre : ajouter ou déplacer un récit ne décale pas l'historique. */
    private static long id(String title) { return FIRST_ID + (title.hashCode() & 0xffffffffL); }

    /** Chaque récit : « ## titre | latitude | longitude | mode | annonce », puis le texte sur les lignes suivantes. */
    public static List<NarrationLogic.Poi> parse(String source) {
        List<NarrationLogic.Poi> out = new ArrayList<>();
        for (String block : ("\n" + source.replace("\r", "")).split("\n## ")) {
            if (block.trim().isEmpty()) continue;
            int end = block.indexOf('\n');
            String[] head = (end < 0 ? block : block.substring(0, end)).split("\\|");
            String text = end < 0 ? "" : block.substring(end).trim().replaceAll("\\s+", " ");
            if (head.length != 5 || text.isEmpty()) throw new IllegalArgumentException("Récit mal formé : " + head[0]);
            String title = head[0].trim();
            out.add(new NarrationLogic.Poi(id(title), title, Double.parseDouble(head[1].trim()),
                    Double.parseDouble(head[2].trim()), text, 10_000));
        }
        return out;
    }
}
