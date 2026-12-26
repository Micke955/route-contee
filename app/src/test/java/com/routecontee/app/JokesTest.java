package com.routecontee.app;
import org.junit.Test;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static org.junit.Assert.*;
public class JokesTest {
    private static Path asset(String name) {
        Path p=Paths.get("src/main/assets",name);
        return Files.exists(p)?p:Paths.get("app").resolve(p);
    }
    private static Jokes jokes() throws Exception { return Jokes.parse(new String(Files.readAllBytes(asset(Jokes.ASSET)),StandardCharsets.UTF_8)); }
    @Test public void everyJokeIsRecorded() throws Exception {
        Jokes j=jokes();
        assertEquals(39,j.all.size());assertEquals(5,j.intros.size());
        assertEquals(39,new HashSet<>(j.all).size());
        List<String> spoken=new ArrayList<>(j.all);spoken.addAll(j.intros);
        for(String s:spoken) {
            assertFalse(s,s.contains("|") || s.contains("  "));
            Path file=asset(SimulationStories.RECORDINGS).resolve(SimulationStories.recording(s));
            assertTrue("Voix manquante : "+s,Files.exists(file) && Files.size(file)>4_000);
        }
    }
    @Test public void noRepeatBeforeTheEndOfTheRound() throws Exception {
        Jokes j=jokes();Set<String> told=new HashSet<>(),heard=new HashSet<>();Random r=new Random(7);
        for(int i=0;i<39;i++)assertTrue(heard.add(j.pick(told,r)));
        assertNotNull(j.pick(told,r));assertEquals(1,told.size());
    }
    @Test public void missingRecordingsAreLeftOut() throws Exception {
        Jokes j=jokes();
        assertEquals(1,j.recorded(Collections.singleton(SimulationStories.recording(j.all.get(3)))).all.size());
    }
    @Test public void jokesAreOccasionalAndStayInsideThePause() {
        Random r=new Random(1);
        for(long gap:new long[]{15_000,60_000,180_000}) {
            int n=0;
            for(int i=0;i<2000;i++){long d=Jokes.delay(false,gap,r);if(d<0)continue;n++;assertTrue(d>=5_000 && d<gap);}
            assertTrue(n>900 && n<1100);
        }
        int n=0;for(int i=0;i<3000;i++)if(Jokes.delay(true,15_000,r)==0)n++;
        assertTrue(n>900 && n<1100);
    }
}
