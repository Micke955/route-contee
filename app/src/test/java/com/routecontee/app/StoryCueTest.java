package com.routecontee.app;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class StoryCueTest {
    @Test public void sidesFollowActualHeading() {
        NarrationLogic.Poi p=new NarrationLogic.Poi(1,"Lieu",46.55,-1.03,"",5000);
        assertEquals(1,StoryCue.around(p,StoryCue.Mode.COTE,46.55,-1.06,0).arrow);
        assertEquals(-1,StoryCue.around(p,StoryCue.Mode.COTE,46.55,-1.06,180).arrow);
    }
    @Test public void departureWithoutHeadingShowsAroundOnlyWhenClose() {
        NarrationLogic.Poi p=new NarrationLogic.Poi(1,"Lieu",46.5552,-1.06067,"",9000);
        assertEquals("Autour de vous",StoryCue.around(p,StoryCue.Mode.COTE,46.555681,-1.057989,Double.NaN).label);
        assertNull(StoryCue.around(p,StoryCue.Mode.COTE,46.7,-1.06,Double.NaN));
    }
    @Test public void sentences() {
        StoryCue side=new StoryCue(StoryCue.Mode.COTE,"X.");
        assertEquals(Arrays.asList("Sur votre droite, dans environ deux kilomètres.","X."),side.sentences(true,2200));
        assertEquals(Arrays.asList("C'est par ici, sur votre gauche.","X."),side.sentences(false,-100));
        assertEquals("Sur votre droite, dans environ quatre kilomètres.",side.sentences(true,9000).get(0));
        assertEquals("Droit devant, dans environ un kilomètre.",StoryCue.position(StoryCue.Mode.TRAVERSE,true,900));
        assertEquals(Collections.singletonList("X."),new StoryCue(StoryCue.Mode.LIBRE,"X.").sentences(true,0));
        assertEquals(18,StoryCue.allPositions().size());
    }
    @Test public void everyAfarPhraseIsRecorded() {
        java.util.Set<String> all=new java.util.TreeSet<>();
        for(int rel=-99;rel<100;rel++)for(int d=1200;d<=15000;d+=100)all.add(StoryCue.afar(rel,d));
        assertEquals(15,all.size());
        assertTrue(all.contains("Plus loin, sur votre droite, à une dizaine de kilomètres."));
        for(String s:all)assertTrue(s,java.nio.file.Files.exists(java.nio.file.Paths.get("src/main/assets/voix",SimulationStories.recording(s))));
    }
}
