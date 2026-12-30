package com.routecontee.app;

import static org.junit.Assert.*;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Test;

/** Voiture en 47, 2, cap au nord, 25 m/s. */
public class AfarTest {
    private static NarrationLogic.Poi at(long id, double north, double east) {
        return new NarrationLogic.Poi(id, "Lieu " + id, 47 + north / 111.195, 2 + east / (111.195 * Math.cos(Math.toRadians(47))), "Texte.", 1000);
    }
    private static NarrationLogic.Choice choose(double speed, NarrationLogic.Poi... p) { return Afar.choose(Arrays.asList(p), 47, 2, 0, speed, null); }

    @Test public void nearestPlaceBesideTheRoad() {
        NarrationLogic.Choice c = choose(25, at(1, 6, 12), at(2, 5, -8), at(3, 2, 20));
        assertEquals(2, c.poi.id);
        assertTrue(c.relativeBearing < 0);
        assertNull("trop loin", choose(25, at(3, 2, 20)));
    }
    @Test public void whatLiesAheadIsKeptForLater() {
        assertNull(choose(25, at(1, 12, .5)));
        assertEquals(2, choose(25, at(1, 12, .5), at(2, 5, 9)).poi.id);
        assertNull("un récit arrive dans la minute", choose(25, at(1, 4.2, 0), at(2, 5, 9)));
    }
    @Test public void neverBehindNorWhenStopped() {
        assertNull(choose(25, at(1, -6, 3)));
        assertNull(choose(0, at(2, 5, 9)));
        assertNull(Afar.choose(Collections.singletonList(at(2, 5, 9)), 47, 2, Double.NaN, 25, null));
    }
    @Test public void placesOnTheChosenRouteAreKept() {
        // La route tourne vers l'est et longera le lieu.
        NarrationLogic.Poi p = at(2, 5, 9), end = at(9, 5, 14), turn = at(8, 5, 0);
        RoutePath route = RoutePath.of(Arrays.asList(new double[]{47, 2}, new double[]{turn.lat, turn.lon}, new double[]{end.lat, end.lon}), null, 19_000, 900);
        assertNull(Afar.choose(Collections.singletonList(p), 47, 2, 0, 25, route));
    }
    @Test public void storiesWrittenForTheSpotStayThere() {
        for (String t : new String[]{"Vous approchez du milieu de la France.", "Tout le nord du Cher est à vos pieds.", "Regardez cette colline.", "Le pont que vous voyez est celui d'un autre.", "Levez la tête, dans cette église."})
            assertTrue(t, Afar.onTheSpot(t));
        for (String t : new String[]{"Un garçon de Cosne jouait du violoncelle.", "Elle regarde. Vous êtes nobles ? demande-t-elle.", "Et voilà une ville."})
            assertFalse(t, Afar.onTheSpot(t));
        NarrationLogic.Poi seen = at(1, 5, 7), told = at(2, 5, 9);
        seen = new NarrationLogic.Poi(1, "Vu", seen.lat, seen.lon, "Regardez cette colline.", 1000);
        assertEquals(2, choose(25, seen, told).poi.id);
    }
    @Test public void askedForAStoryEvenWhenParked() {
        java.util.List<NarrationLogic.Poi> l = Arrays.asList(at(1, 14, 2), at(2, -5, 3));
        assertEquals("sans cap, le plus proche", 2, Afar.nearest(l, 47, 2, Double.NaN, 0, null).poi.id);
        assertEquals("avec un cap, jamais derrière", 1, Afar.nearest(l, 47, 2, 0, 0, null).poi.id);
        assertNull(Afar.nearest(Collections.singletonList(at(3, 16, 0)), 47, 2, Double.NaN, 0, null));
    }
}
