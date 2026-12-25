package com.routecontee.app;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
public class StoryTrailTest {
    private static final List<double[]> ROUTE=Arrays.asList(SimulationRoute.MORILLON_SAINTE_HERMINE);
    static List<NarrationLogic.Poi> stories() throws Exception {
        Path p=Paths.get("src/main/assets",SimulationStories.ASSET);
        if(!Files.exists(p))p=Paths.get("app").resolve(p);
        return SimulationStories.parse(new String(Files.readAllBytes(p),StandardCharsets.UTF_8));
    }
    /** Rejoue la route avec un GPS bruité ; renvoie les titres lus, dans l'ordre. */
    static List<String> drive(List<double[]> road,double kmh,double pause,double shiftNorth) throws Exception {
        List<NarrationLogic.Poi> all=stories();
        StoryTrail trail=new StoryTrail(ROUTE,all);
        List<double[]> points=RouteGeometry.sample(road,kmh/3.6*3);
        Random noise=new Random(7);List<String> told=new ArrayList<>();double free=0,t=0;
        for(int i=1;i<points.size();i++,t+=3) {
            double[] a=points.get(i-1),b=points.get(i);
            trail.moveTo(b[0]+shiftNorth/111195+noise.nextGaussian()*.0001,b[1]+noise.nextGaussian()*.0001);
            if(t<free)continue;
            NarrationLogic.Poi p=trail.next(NarrationLogic.bearing(a[0],a[1],b[0],b[1]),kmh/3.6);
            if(p==null)continue;
            trail.remove(p.id);told.add(p.title);free=t+p.text.length()/16.0+pause;
        }
        return told;
    }
    private static List<String> titles() throws Exception {List<String> l=new ArrayList<>();for(NarrationLogic.Poi p:stories())l.add(p.title);return l;}

    @Test public void everyStoryPlaysOnTheRealDrive() throws Exception {
        for(double speed:new double[]{70,110,130}) {
            List<String> told=drive(ROUTE,speed,15,0);
            assertEquals("à "+speed+" km/h",new TreeSet<>(titles()),new TreeSet<>(told));
            assertEquals(titles().get(0),told.get(0));
            assertEquals(titles().get(48),told.get(48));
        }
    }
    @Test public void departureStoryStartsAtOnce() throws Exception {
        StoryTrail trail=new StoryTrail(ROUTE,stories());int metres=0;
        for(double[] p:RouteGeometry.sample(ROUTE,50)){trail.moveTo(p[0],p[1]);if(trail.next(0,15)!=null)break;metres+=50;}
        assertTrue("après "+metres+" m",metres<=400);
        assertEquals(titles().get(0),trail.next(0,15).title);
    }
    @Test public void parallelRoadStillWorks() throws Exception { assertTrue(drive(ROUTE,110,15,3000).size()>=47); }
    @Test public void returnTripSkipsDepartureAndArrival() throws Exception {
        List<double[]> back=new ArrayList<>(ROUTE);Collections.reverse(back);
        List<String> told=drive(back,110,15,0);
        assertEquals(47,told.size());
        assertFalse(told.contains(titles().get(0)));assertFalse(told.contains(titles().get(48)));
    }
    @Test public void nothingFarAwayAndNothingWhenParked() throws Exception {
        assertTrue(drive(Arrays.asList(new double[]{48.85,2.35},new double[]{50.63,3.06}),110,15,0).isEmpty());
        StoryTrail trail=new StoryTrail(ROUTE,stories());
        for(int i=0;i<50;i++){trail.moveTo(46.083+(i%2)*.0002,6.681);assertNull(trail.next(Double.NaN,0));}
    }
    @Test public void offRouteUsesThePlaceItself() throws Exception {
        // Vers Boussac, à une quinzaine de kilomètres de l'itinéraire.
        List<String> told=drive(Arrays.asList(new double[]{46.50,2.215},new double[]{46.345,2.215}),80,15,0);
        assertEquals(1,told.size());assertTrue(told.get(0).startsWith("La Dame"));
    }
    @Test public void sameTownIsNotToldTwice() throws Exception {
        List<NarrationLogic.Poi> all=stories();
        assertTrue(StoryTrail.covers(all,new NarrationLogic.Poi(1,"Cluses",46.06,6.58,"",9000)));
        assertTrue(StoryTrail.covers(all,new NarrationLogic.Poi(1,"Niort",46.32,-.46,"",9000)));
        assertFalse(StoryTrail.covers(all,new NarrationLogic.Poi(1,"Abbaye de Cluny",46.434,4.659,"",9000)));
        assertFalse(StoryTrail.covers(all,new NarrationLogic.Poi(1,"Cluses",48.0,2.0,"",9000)));
        assertFalse(StoryTrail.covers(all,new NarrationLogic.Poi(1,"Scionzier",46.06,6.55,"",9000)));
    }
    @Test public void simulationDoesNotConsumeRealStories() {
        long id=SimulationStories.FIRST_ID+0xffffffffL;
        assertNotEquals(id,SimulationStories.visitId(id));
        assertTrue(SimulationStories.visitId(SimulationStories.FIRST_ID)>id);
        assertTrue(SimulationStories.isStory(SimulationStories.visitId(id)));
    }
}
