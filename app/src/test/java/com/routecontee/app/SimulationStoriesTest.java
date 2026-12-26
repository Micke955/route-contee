package com.routecontee.app;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
public class SimulationStoriesTest {
    private static List<NarrationLogic.Poi> stories() throws Exception { return SimulationStories.parse(source()); }
    static String source() throws Exception {
        Path p=Paths.get("src/main/assets",SimulationStories.ASSET);
        if(!Files.exists(p))p=Paths.get("app").resolve(p);
        return new String(Files.readAllBytes(p),StandardCharsets.UTF_8);
    }
    @Test public void storiesAreCompleteAndSpeakable() throws Exception {
        List<NarrationLogic.Poi> all=stories();
        assertEquals(49,all.size());
        Set<Long> ids=new HashSet<>();
        for(NarrationLogic.Poi p:all) {
            assertTrue(p.title,ids.add(p.id));
            assertTrue(p.title,SimulationStories.isStory(p.id));
            assertTrue(p.title,p.text.length()>700 && p.text.length()<1200);
            assertTrue(p.title,".!?".indexOf(p.text.charAt(p.text.length()-1))>=0);
            assertFalse(p.title,p.text.matches(".*[#|*_\\[\\]()].*"));
            assertEquals(p.title,p.text,String.join(" ",QwenText.chunks(p.text)));
        }
    }
    @Test public void storiesStayNearTheRoute() throws Exception {
        List<double[]> route=Arrays.asList(SimulationRoute.MORILLON_SAINTE_HERMINE);
        for(NarrationLogic.Poi p:stories())assertTrue(p.title,RouteGeometry.distanceToRoute(p.lat,p.lon,route)<15500);
    }
    @Test public void playlistKeepsEveryStoryInFileOrder() throws Exception {
        List<NarrationLogic.Poi> all=stories();
        SimulationPlaylist list=SimulationPlaylist.ordered(all);
        for(NarrationLogic.Poi p:all){assertEquals(p.id,list.peek().id);list.advance();}
        assertNull(list.peek());
    }
    @Test public void everyStoryHasItsRecording() throws Exception {
        Path folder=Paths.get("src/main/assets",SimulationStories.RECORDINGS);
        if(!Files.exists(folder))folder=Paths.get("app").resolve(folder);
        assertTrue(Files.size(folder.resolve(TourService.MUSIC))>5_000);
        for(NarrationLogic.Poi p:stories()) {
            Path file=folder.resolve(SimulationStories.recording(p.text));
            assertTrue("Voix manquante : "+p.title,Files.exists(file) && Files.size(file)>100_000);
        }
        List<String> announces=new ArrayList<>(StoryCue.allPositions());
        for(StoryCue c:SimulationStories.cues(source()).values())announces.add(c.place);
        for(String s:announces)assertTrue("Annonce manquante : "+s,Files.exists(folder.resolve(SimulationStories.recording(s))));
    }
    @Test(expected=IllegalArgumentException.class) public void malformedStoryIsRejected() {SimulationStories.parse("## Titre sans position\nTexte.");}
}
