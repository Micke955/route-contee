package com.routecontee.app;

import org.junit.Test;
import java.util.*;
import java.nio.file.*;
import static org.junit.Assert.*;

/** Régressions du départ libre : coordonnées GPS réelles, aucun tracé de démonstration. */
public class FreeVisitTest {
    private static NarrationLogic.Poi p(long id,String title,double lat,double lon){return new NarrationLogic.Poi(id,title,lat,lon,"Récit.",39871);}
    private static final double LAT=46.555681,LON=-1.057989;
    @Test public void parkedAtSainteHermineFindsTheLocalPlace() {
        var local=p(2854258,"Sainte-Hermine",46.5552,-1.06067);
        var far=p(999,"Fontenay-le-Comte",46.466,-.806);
        assertSame(local, FreeVisit.choose(List.of(far,local),LAT,LON,Double.NaN,0).poi);
    }
    @Test public void noFontenayCountdownWhenLeavingTowardsLucon() {
        var far=p(999,"Fontenay-le-Comte",46.466,-.806);
        assertNull(Countdown.Next.nearby(far,LAT,LON,210,17,0,false));
        assertNull(FreeVisit.choose(List.of(far),LAT,LON,210,17));
    }
    @Test public void noPredeterminedArrivalAtSainteHermine() {
        var local=p(1,"Sainte-Hermine",46.5552,-1.06067);
        var departure=FreeVisit.choose(List.of(local),LAT,LON,270,9);
        assertNotNull(departure);assertEquals("Sainte-Hermine",departure.poi.title);
        assertFalse(NarrationLogic.intro(departure,true).contains("bout de notre route"));
    }
    @Test public void noNoirmoutierWhenLeavingLaRoche() {
        var island=p(91122,"Noirmoutier",46.99226,-2.25828);
        assertNull(FreeVisit.choose(List.of(island),46.66938,-1.41872,300,25));
        assertNull(Countdown.Next.nearby(island,46.66938,-1.41872,300,25,0,false));
    }
    @Test public void aUTurnCanFindPreviouslyPassedPlace() {
        var east=new NarrationLogic.Poi(1,"Lieu à l'est",46.55,-1.01,"Récit.",39871,110);
        var places=new ArrayList<>(List.of(east));
        assertNull(FreeVisit.choose(places,46.55,-1.06,270,36));
        assertEquals(1,places.size());
        assertSame(east,FreeVisit.choose(places,46.55,-1.06,90,36).poi);
    }
    @Test public void approachingLuconUsesTheRealDistance() {
        var tower=p(8650852,"Château d'eau de Luçon",46.45806,-1.16583);
        assertNull(FreeVisit.choose(List.of(tower),LAT,LON,210,20));
        var selected=FreeVisit.choose(List.of(tower),46.47,-1.165,180,22);
        assertNotNull(selected);assertEquals(tower.id,selected.poi.id);assertTrue(selected.distance<1500);
    }
    @Test public void anyRegionWorksWithoutAPresetRoute() {
        var paris=p(42,"Paris",48.8565,2.351);
        var marseille=p(43,"Marseille",43.2965,5.3698);
        var all=List.of(paris,marseille);
        assertSame(paris,FreeVisit.choose(all,48.8566,2.3522,Double.NaN,0).poi);
        assertSame(marseille,FreeVisit.choose(all,43.2964,5.3699,Double.NaN,0).poi);
    }
    @Test public void emptyCatalogueIsSafe() {
        assertNull(FreeVisit.choose(List.of(),LAT,LON,Double.NaN,0));
    }
    @Test public void historicRouteIsNotReferencedByLiveCode() throws Exception {
        Path root=Paths.get("src/main/java/com/routecontee/app");
        if(!Files.exists(root))root=Paths.get("app").resolve(root);
        for(String file:List.of("TourService.java","MainActivity.java","TripActivity.java","RouteMapView.java","StoryBook.java")) {
            String s=new String(Files.readAllBytes(root.resolve(file)),java.nio.charset.StandardCharsets.UTF_8);
            assertFalse(file,s.contains("SimulationRoute"));
            assertFalse(file,s.contains("StoryTrail"));
            assertFalse(file,s.contains("MORILLON_SAINTE_HERMINE"));
        }
        assertFalse(Files.exists(root.resolve("SimulationRoute.java")));
    }
}
