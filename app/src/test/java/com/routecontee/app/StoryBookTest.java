package com.routecontee.app;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
public class StoryBookTest {
    private static StoryBook book() throws Exception {
        Path p=Paths.get("src/main/assets",StoryBook.NAMES);
        if(!Files.exists(p))p=Paths.get("app").resolve(p);
        return StoryBook.parse(SimulationStoriesTest.source(),new String(Files.readAllBytes(p),StandardCharsets.UTF_8));
    }
    @Test public void originalRecordingsRemainAvailable() throws Exception {
        StoryBook b=book();
        assertEquals(49,b.entries.size());assertEquals(46,b.minutes);
        StoryBook.Entry rock=b.entries.get(16);
        assertEquals("La roche de Solutré",rock.name);assertEquals(17,rock.number);assertEquals(53,rock.seconds);
        for(StoryBook.Entry e:b.entries)assertTrue(e.name,e.seconds>40 && e.seconds<80 && e.name.length()<=26);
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
    @Test public void archiveStoriesHaveTheirOwnCoordinates() throws Exception {
        StoryBook b=book();
        for(StoryBook.Entry e:b.entries) {
            assertTrue(Double.isFinite(e.poi.lat));assertTrue(Double.isFinite(e.poi.lon));
            assertTrue(Math.abs(e.poi.lat)<=90);assertTrue(Math.abs(e.poi.lon)<=180);
            assertTrue(new Library.Story(e).included());
        }
    }
    @Test public void awayFromTheRouteTheHeadingDecides() {
        NarrationLogic.Poi east=new NarrationLogic.Poi(1,"X",48,2.03,"",9000);
        assertEquals("À droite · 2 km",StoryCue.around(east,StoryCue.Mode.COTE,48,2,0).label);
        assertEquals("À gauche · 2 km",StoryCue.around(east,StoryCue.Mode.COTE,48,2,180).label);
        assertEquals("Droit devant · 2 km",StoryCue.around(east,StoryCue.Mode.COTE,48,2,90).label);
        assertTrue(StoryCue.around(east,StoryCue.Mode.COTE,48,2,270).label.startsWith("Derrière vous"));
        assertNull(StoryCue.around(east,StoryCue.Mode.COTE,48,2,Double.NaN));
    }
}
