package com.routecontee.app;

import org.junit.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import static org.junit.Assert.*;

public class MascotMotionTest {
    @Test public void actualEnergyClosesMouthInSilence() {
        MascotMotion.Energy e = new MascotMotion.Energy();
        e.add(0, 0); e.add(50000, 0);
        e.add(75000, .06f); e.add(90000, -.06f);
        e.add(145000, .35f); e.add(175000, -.35f);
        e.add(215000, 0);
        byte[] levels = e.finish();
        assertArrayEquals(new byte[]{0,1,2,0}, levels);
        assertEquals(2,MascotMotion.mouth(levels, 150));
        assertEquals(0,MascotMotion.mouth(levels, 15));
        assertEquals(0,MascotMotion.mouth(levels, 220));
        // Une reprise ou un déplacement dans le récit utilise à nouveau la position de lecture.
        assertEquals(1,MascotMotion.mouth(levels, 80));
    }
    @Test public void pauseAndMusicNeverMoveTheFace() {
        for(long time=0;time<20000;time+=70) assertEquals(0,MascotMotion.frame(-1,time));
    }
    @Test public void blinkOnlyBetweenSyllables() {
        assertEquals(6, MascotMotion.frame(0, 4700));
        assertEquals(0, MascotMotion.frame(0, 5000));
        assertEquals(2, MascotMotion.frame(2, 4700));
        assertEquals(910,MascotMotion.gifTime(6));
    }
    @Test public void emptyAndUnsupportedSignalHasBoundedFallback() {
        for(int i=0;i<2000;i+=70) {
            int m=MascotMotion.mouth(new byte[0],i);
            assertTrue(m>=0 && m<=2);
        }
        MascotMotion.Energy e=new MascotMotion.Energy();
        e.add(-1,.5f);e.add(240_000_000L,.5f);e.add(0,Float.NaN);
        assertEquals(0,e.finish().length);
    }
    @Test public void originalGifIsPackaged() throws Exception {
        Path p=Paths.get("src/main/assets/mascotte.gif");
        if(!Files.exists(p))p=Paths.get("app").resolve(p);
        byte[] data=Files.readAllBytes(p);
        assertTrue(data.length>100_000);
        assertEquals('G',data[0]);assertEquals('I',data[1]);assertEquals('F',data[2]);
    }
}
