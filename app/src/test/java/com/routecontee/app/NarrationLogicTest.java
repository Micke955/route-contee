package com.routecontee.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

public class NarrationLogicTest {

    // Position sur l'A1 au sud de Senlis, cap plein nord.
    private static final double LAT = 49.15;
    private static final double LON = 2.56;
    private static final double SPEED_130 = 130 / 3.6;

    private static NarrationLogic.Poi poi(long id, String title, double lat, double lon, int length) {
        return new NarrationLogic.Poi(id, title, lat, lon, "Texte.", length);
    }

    @Test
    public void cleanRemovesParenthesesAndReferences() {
        String s = NarrationLogic.clean(
                "Senlis (prononcé [sɑ̃lis] (écouter)) est une commune française , située dans l'Oise (60)[1].");
        assertEquals("Senlis est une commune française, située dans l'Oise.", s);
    }

    @Test
    public void cleanCutsAtCompleteSentenceUnder700() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 40; i++) sb.append("Ceci est la phrase numéro ").append(i).append(". ");
        String s = NarrationLogic.clean(sb.toString());
        assertTrue(s.length() <= NarrationLogic.MAX_SPOKEN_CHARS);
        assertTrue(s.endsWith("."));
    }

    @Test
    public void boringTitlesAreExcluded() {
        assertTrue(NarrationLogic.isBoring("Gare de Senlis"));
        assertTrue(NarrationLogic.isBoring("Échangeur de Chamant"));
        assertTrue(NarrationLogic.isBoring("Lycée Hugues-Capet"));
        assertTrue(NarrationLogic.isBoring("Liste des monuments historiques de l'Oise"));
        assertTrue(NarrationLogic.isBoring("Rue de la République (Senlis)"));
        assertFalse(NarrationLogic.isBoring("Senlis"));
        assertFalse(NarrationLogic.isBoring("Cathédrale Notre-Dame de Senlis"));
        assertFalse(NarrationLogic.isBoring("Bataille de la Somme"));
    }

    @Test
    public void shortArticlesAreRejected() {
        String extract = "Un texte assez long pour être lu à voix haute dans la voiture, avec plusieurs mots utiles.";
        assertFalse(NarrationLogic.isAcceptable("Hameau", 1_200, extract));
        assertTrue(NarrationLogic.isAcceptable("Senlis", 40_000, extract));
    }

    @Test
    public void angleDiffIsNormalized() {
        assertEquals(20, NarrationLogic.angleDiff(10, 350), 1e-9);
        assertEquals(-90, NarrationLogic.angleDiff(-90, 0), 1e-9);
        assertEquals(-20, NarrationLogic.angleDiff(170, -170), 1e-9);
    }

    @Test
    public void projectMovesAboutTheRightDistance() {
        double[] p = NarrationLogic.project(LAT, LON, 0, 4_000);
        assertEquals(4_000, NarrationLogic.distance(LAT, LON, p[0], p[1]), 5);
        assertTrue(p[0] > LAT);
    }

    @Test
    public void triggerDistanceIsBounded() {
        assertEquals(1_200, NarrationLogic.triggerDistance(0), 1e-9);
        assertEquals(SPEED_130 * 75, NarrationLogic.triggerDistance(SPEED_130), 1e-6); // ≈ 2,7 km
        assertEquals(4_000, NarrationLogic.triggerDistance(100), 1e-9);
    }

    @Test
    public void choosesAheadPlaceWithinRange() {
        List<NarrationLogic.Poi> c = new ArrayList<>();
        double[] ahead2km = NarrationLogic.project(LAT, LON, 0, 2_000);
        double[] ahead8km = NarrationLogic.project(LAT, LON, 0, 8_000);
        c.add(poi(1, "Proche", ahead2km[0], ahead2km[1], 10_000));
        c.add(poi(2, "Trop loin", ahead8km[0], ahead8km[1], 60_000));
        NarrationLogic.Choice ch = NarrationLogic.choose(c, LAT, LON, 0, SPEED_130);
        assertNotNull(ch);
        assertEquals(1, ch.poi.id);
        assertEquals(2, c.size()); // le lieu lointain reste en attente
    }

    @Test
    public void passedPlacesAreDropped() {
        List<NarrationLogic.Poi> c = new ArrayList<>();
        double[] behind = NarrationLogic.project(LAT, LON, 180, 5_000);
        c.add(poi(1, "Dépassé", behind[0], behind[1], 50_000));
        assertNull(NarrationLogic.choose(c, LAT, LON, 0, SPEED_130));
        assertTrue(c.isEmpty());
    }

    @Test
    public void importanceAndProximityAreCombined() {
        List<NarrationLogic.Poi> c = new ArrayList<>();
        double[] a = NarrationLogic.project(LAT, LON, 10, 2_500);
        double[] b = NarrationLogic.project(LAT, LON, -10, 1_500);
        c.add(poi(1, "Ville importante", a[0], a[1], 60_000));
        c.add(poi(2, "Petit village", b[0], b[1], 4_000));
        assertEquals(1, NarrationLogic.choose(c, LAT, LON, 0, SPEED_130).poi.id);
    }

    @Test
    public void introGivesSideAndDistance() {
        NarrationLogic.Poi p = poi(1, "Senlis (Oise)", 0, 0, 1);
        assertEquals("Sur votre droite, à environ 3 kilomètres : Senlis.",
                NarrationLogic.intro(new NarrationLogic.Choice(p, 3_100, 60), true));
        assertEquals("Sur votre gauche, à environ un kilomètre : Senlis.",
                NarrationLogic.intro(new NarrationLogic.Choice(p, 1_200, -60), true));
        assertEquals("Droit devant, à environ 2 kilomètres : Senlis.",
                NarrationLogic.intro(new NarrationLogic.Choice(p, 2_000, 5), true));
        assertEquals("Tout près d'ici : Senlis.",
                NarrationLogic.intro(new NarrationLogic.Choice(p, 400, 60), true));
    }

    @Test
    public void simulationRouteIsPlausible() {
        double total = 0;
        double[][] r = SimulationRoute.MORILLON_SAINTE_HERMINE;
        for (int i = 0; i < r.length - 1; i++) {
            total += NarrationLogic.distance(r[i][0], r[i][1], r[i + 1][0], r[i + 1][1]);
        }
        // Morillon → Sainte-Hermine par les passages du parcours pilote ≈ 754 km.
        assertTrue("longueur " + total, total > 740_000 && total < 770_000);
        assertTrue("départ Morillon", NarrationLogic.distance(r[0][0],r[0][1],46.062,6.6717)<1000);
        double[] end=r[r.length-1];
        assertTrue("arrivée Sainte-Hermine", NarrationLogic.distance(end[0],end[1],46.5519,-1.0881)<1000);
        java.util.List<double[]> line=java.util.Arrays.asList(r);
        assertTrue("passage N145 près de Guéret", RouteGeometry.distanceToRoute(46.183395,1.872810,line)<200);
        assertTrue("passage D942 près du Dorat", RouteGeometry.distanceToRoute(46.213272,1.079346,line)<200);
    }

    @Test public void incompleteShortTextIsNotSpoken() {
        assertEquals("", NarrationLogic.clean("Une introduction sans fin de phrase"));
    }
    @Test public void hugeSingleSentenceIsNotCutMidway() {
        assertEquals("", NarrationLogic.clean("mot ".repeat(300)));
    }
    @Test public void completeShortSentenceIsKeptBeforeLongTail() {
        assertEquals("Un lieu historique.", NarrationLogic.clean("Un lieu historique. " + "mot ".repeat(300)));
    }
    @Test public void exactLimitRemainsAtMost700() {
        String input = "x".repeat(699) + ".";
        assertEquals(700, NarrationLogic.clean(input).length());
    }

    @Test public void truncationIgnoresAbbreviationsAndInitials() {
        String first = "Le village possède une église romane.";
        for (String tail : new String[]{"Il fut acheté par M. Dupont", "Il date de 50 av. J.-C. environ",
                "On y vit V. Hugo", "On doit le pont à J.-B. Colbert", "C'est l'œuvre d'E. Viollet",
                "Il date du XIXe s. environ", "Il compte 300 hab. environ"}) {
            String text = first + " " + tail + " mot".repeat(300);
            assertEquals(tail, first, NarrationLogic.truncateAtSentence(text, 100));
        }
    }

    @Test public void truncationKeepsRealSentenceEnds() {
        String dated = "Le site est occupé dès 50 av. J.-C.";
        assertEquals(dated, NarrationLogic.truncateAtSentence(dated + " Il est ensuite" + " mot".repeat(300), 100));
        assertEquals("Il fut vendu en 1850.", NarrationLogic.truncateAtSentence("Il fut vendu en 1850. Puis" + " mot".repeat(300), 100));
        assertEquals("Texte complet de M.", NarrationLogic.truncateAtSentence("Texte complet de M.", 100));
        assertEquals("Quel site !", NarrationLogic.truncateAtSentence("Quel site ! Il" + " mot".repeat(300), 100));
    }

    @Test public void resumesFromTheCurrentSentence() {
        String text = "Première phrase. Il vit M. Dupont ici. Dernière phrase.";
        assertEquals(text, NarrationLogic.resumeText(text, 5));
        assertEquals("Il vit M. Dupont ici. Dernière phrase.", NarrationLogic.resumeText(text, text.indexOf("Dupont") + 2));
        assertEquals("Dernière phrase.", NarrationLogic.resumeText(text, text.length()));
        assertEquals(0, NarrationLogic.rewind(900));
        assertEquals(8000, NarrationLogic.rewind(10000));
    }
}
