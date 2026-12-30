package com.routecontee.app;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class LibraryTest {
    private static final String LINE="342301\t47.08210\t2.39920\t31\tCathédrale\tÀ Bourges, cherchez une nef.";
    @Test public void listsAreRead() {
        Library.Department d=Library.departments("18\tCher\t46.4\t47.6\t1.8\t3.0\t53\n").get(0);
        assertEquals("Cher",d.name);assertEquals(53,d.count);
        assertTrue(d.near(47.08,2.4));assertTrue(d.near(47.7,2.4));assertFalse(d.near(48.85,2.35));
        Library.Story s=Library.stories("18",LINE+"\n").get(0);
        assertEquals(342301,s.poi.id);assertEquals(31,s.seconds);assertEquals("18",s.department);
        assertTrue(s.fileName().matches("342301-[0-9a-f]{16}\\.ogg"));
        assertNotEquals(s.fileName(),Library.stories("18",LINE+" Bis.").get(0).fileName());
    }
    @Test public void longStoriesStartEarlier() {
        NarrationLogic.Poi small=new NarrationLogic.Poi(1,"A",47,2,"",1,50),big=new NarrationLogic.Poi(2,"B",47,2,"",1,95),huge=new NarrationLogic.Poi(3,"C",47,2,"",1,170);
        assertEquals(NarrationLogic.triggerDistance(25),NarrationLogic.trigger(small,25),1);
        assertEquals(25*103,NarrationLogic.trigger(big,25),1);
        assertEquals(4500,NarrationLogic.trigger(huge,36),1);
        assertEquals(1200,NarrationLogic.trigger(huge,0),1);
        // À portée du long récit, pas encore du court.
        assertNotNull(NarrationLogic.choose(new ArrayList<>(Arrays.asList(big)),46.9785,2,0,25));
        assertNull(NarrationLogic.choose(new ArrayList<>(Arrays.asList(small)),46.9785,2,0,25));
    }
    @Test public void qwenWaitsOnlyForAStoryAhead() {
        List<NarrationLogic.Poi> l=Collections.singletonList(Library.stories("18",LINE).get(0).poi);
        // 10 km avant, vers le nord à 90 km/h : cinq minutes environ avant de l'entendre.
        assertFalse(Library.soon(l,46.992,2.3992,0,25,180));assertTrue(Library.soon(l,46.992,2.3992,0,25,400));
        assertTrue(Library.soon(l,47.05,2.3992,0,25,180));
        // Déjà dépassé, même à quelques kilomètres : Qwen peut travailler.
        assertFalse(Library.soon(l,47.2,2.3992,0,25,180));assertFalse(Library.soon(new ArrayList<>(),47.08,2.4,0,25,180));
    }
    @Test public void voicesAheadAreDownloadedFirst() {
        List<Library.Story> l=Library.stories("18","1\t47.3\t2\t60\tDevant\tA.\n2\t46.9\t2\t60\tDerrière\tB.\n3\t47.05\t2\t60\tTout près\tC.");
        Library.aheadFirst(l,47,2,0);
        assertEquals(3,l.get(0).poi.id);assertEquals(1,l.get(1).poi.id);assertEquals(2,l.get(2).poi.id);
        Library.aheadFirst(l,47,2,Double.NaN);
        assertEquals(2,l.get(1).poi.id);
    }
    @Test(expected=IllegalArgumentException.class) public void pathsAreRefused() { Library.departments("../x\tX\t1\t2\t3\t4\t5"); }
    @Test public void everyPositionPhraseIsRecorded() {
        List<String> known=StoryCue.allPositions();
        for(int rel=-180;rel<=180;rel+=5)for(int d=0;d<=4000;d+=250) {
            List<String> p=Library.position(new NarrationLogic.Choice(null,d,rel),true);
            assertTrue(p.get(0),known.contains(p.get(0)));
        }
        assertEquals("Sur votre droite, dans environ deux kilomètres.",Library.position(new NarrationLogic.Choice(null,2000,40),true).get(0));
        assertEquals("Derrière vous, sur la gauche.",Library.position(new NarrationLogic.Choice(null,1000,-150),true).get(0));
        assertTrue(Library.position(new NarrationLogic.Choice(null,2000,40),false).isEmpty());
    }
    @Test public void countryStoriesBelongToADepartment() {
        assertEquals("R18",Library.departments("R18\tCher\t47\t47\t2.4\t2.4\t5").get(0).code);
        assertTrue(Library.regional(910001801));assertFalse(Library.regional(900000063));assertFalse(Library.regional(17000000));
        List<Library.Story> l=new ArrayList<>(Library.stories("18",LINE));
        l.addAll(Library.stories("36","5\t46.8\t1.7\t60\tChâteauroux\tB."));
        l.addAll(Library.stories("R18","910001801\t46.81\t1.71\t40\tLes birettes\tC."));
        assertEquals("36",Library.home(l,46.81,1.71));assertEquals("18",Library.home(l,47,2.4));
        assertNull(Library.home(new ArrayList<>(),47,2.4));
        for(String s:StoryCue.REGION)assertTrue(s,java.nio.file.Files.exists(java.nio.file.Paths.get("src/main/assets/voix",SimulationStories.recording(s))));
    }
    @Test public void sameStoryIsToldOnce() {
        Twins.use("910000104\t12\n910000105\t12\n");
        assertEquals(java.util.Arrays.asList(910000104L,910000105L),Twins.of(12));
        assertEquals(java.util.Collections.singletonList(12L),Twins.of(910000104));
        assertTrue(Twins.of(99).isEmpty());
        Twins.use("");assertTrue(Twins.of(12).isEmpty());
    }
}
