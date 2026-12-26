package com.routecontee.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class QwenCoolingTest {
    @Test public void restsWhenWarmThenResumesAlone() {
        QwenCooling c=new QwenCooling();
        assertFalse(c.rest(QwenCooling.MODERATE,0));
                assertTrue(c.rest(QwenCooling.SEVERE,60_000));
        assertTrue(c.rest(QwenCooling.MODERATE,60_000+QwenCooling.REST-1));
        assertFalse(c.rest(QwenCooling.MODERATE,60_000+QwenCooling.REST));
        assertTrue(c.rest(QwenCooling.CRITICAL,900_000)); // et ainsi de suite, sans limite
    }
    @Test public void breathesBetweenJobsWhenLukewarm() {
        QwenCooling c=new QwenCooling();
        c.breathe(1,0);assertFalse(c.resting());
        c.breathe(QwenCooling.MODERATE,0);
        assertTrue(c.rest(QwenCooling.MODERATE,1));assertFalse(c.rest(QwenCooling.MODERATE,QwenCooling.BREATH));
    }
    @Test public void otherReasonsAlsoEnd() {
        QwenCooling c=new QwenCooling();
        c.pause(0,10_000);
        assertTrue(c.rest(0,9_999));assertFalse(c.rest(0,10_000));
    }
    @Test public void remainingTimeIsReadable() {
        assertEquals("",QwenPlan.remaining(1000,0));
        assertEquals("environ 1 min",QwenPlan.remaining(10,100));
        assertEquals("environ 2 h 05",QwenPlan.remaining(75_000,100));
        assertEquals("environ 1 h",QwenPlan.remaining(36_000,100));
    }
}
