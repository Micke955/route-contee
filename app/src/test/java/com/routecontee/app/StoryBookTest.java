package com.routecontee.app;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
public class StoryBookTest {
    private static final List<double[]> ROUTE=Arrays.asList(SimulationRoute.MORILLON_SAINTE_HERMINE);
    private static StoryBook book() throws Exception {
        Path p=Paths.get("src/main/assets",StoryBook.NAMES);
        if(!Files.exists(p))p=Paths.get("app").resolve(p);
        return StoryBook.parse(SimulationStoriesTest.source(),new String(Files.readAllBytes(p),StandardCharsets.UTF_8));
    }
    @Test public void figuresShownOnTheHomeScreen() throws Exception {
        StoryBook b=book();
        assertEquals(49,b.entries.size());assertEquals(747,b.km);assertEquals(46,b.minutes);
        StoryBook.Entry rock=b.entries.get(16);
        assertEquals("La roche de Solutré",rock.name);assertEquals(17,rock.number);assertEquals(205,rock.km);assertEquals(53,rock.seconds);
        int before=-1;
        for(StoryBook.Entry e:b.entries){assertTrue(e.name,e.km>=before && e.seconds>40 && e.seconds<80 && e.name.length()<=26);before=e.km;}
        assertSame(rock,b.find(rock.poi.id));assertSame(rock,b.find(SimulationStories.visitId(rock.poi.id)));assertNull(b.find(12));
    }
    @Test public void times() {
        assertEquals("53 s",StoryBook.length(53));assertEquals("1 min",StoryBook.length(60));assertEquals("1 min 05",StoryBook.length(65));
        assertEquals("0:09",StoryBook.clock(9900));assertEquals("1:05",StoryBook.clock(65000));
    }
    @Test public void whereToLookOnScreen() {
        check("À gauche · 2 km",-1,StoryCue.where(StoryCue.Mode.COTE,false,2100));
        check("À droite",1,StoryCue.where(StoryCue.Mode.COTE,true,300));
        check("Derrière vous, à droite",0,StoryCue.where(StoryCue.Mode.COTE,true,-900));
        check("Droit devant · 1 km",2,StoryCue.where(StoryCue.Mode.TRAVERSE,true,900));
        check("Autour de vous",0,StoryCue.where(StoryCue.Mode.TRAVERSE,true,0));
        check("Autour de vous",0,StoryCue.where(StoryCue.Mode.LIBRE,true,3000));
    }
    private static void check(String label,int arrow,StoryCue.Where w){assertEquals(label,w.label);assertEquals(arrow,w.arrow);}
    @Test public void nextStoryAndDistanceFollowTheCar() throws Exception {
        StoryBook b=book();List<NarrationLogic.Poi> all=StoryTrailTest.stories();
        StoryTrail trail=new StoryTrail(ROUTE,all);
        assertNull(trail.upcoming());
        NarrationLogic.Poi cluny=all.get(17);
        List<double[]> road=RouteGeometry.sample(ROUTE,100);
        for(double[] p:road.subList(2000,2080))trail.moveTo(p[0],p[1]);
        for(int i=0;i<17;i++)trail.remove(all.get(i).id);
        assertEquals("Cluny",b.find(trail.upcoming().id).name);
        assertEquals(b.entries.get(17).km-208,trail.ahead(cluny)/1000,1.5);
        assertEquals("À droite · 9 km",trail.where(cluny,StoryCue.Mode.COTE,0).label);
        // Au retour, le lieu est derrière et le prochain récit n'est plus Cluny.
        List<double[]> back=new ArrayList<>(road.subList(1950,2080));Collections.reverse(back);
        for(double[] p:back)trail.moveTo(p[0],p[1]);
        assertNull(trail.upcoming());
        assertEquals("Derrière vous, à gauche",trail.where(cluny,StoryCue.Mode.COTE,0).label);
    }
    @Test public void awayFromTheRouteTheHeadingDecides() {
        NarrationLogic.Poi east=new NarrationLogic.Poi(1,"X",48,2.03,"",9000);
        assertEquals("À droite · 2 km",StoryTrail.around(east,StoryCue.Mode.COTE,48,2,0).label);
        assertEquals("À gauche · 2 km",StoryTrail.around(east,StoryCue.Mode.COTE,48,2,180).label);
        assertEquals("Droit devant · 2 km",StoryTrail.around(east,StoryCue.Mode.COTE,48,2,90).label);
        assertTrue(StoryTrail.around(east,StoryCue.Mode.COTE,48,2,270).label.startsWith("Derrière vous"));
        assertNull(StoryTrail.around(east,StoryCue.Mode.COTE,48,2,Double.NaN));
    }
}
