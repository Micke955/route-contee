package com.routecontee.app;
import org.junit.Test;
import static org.junit.Assert.*;
public class CountdownTest {
    private static NarrationLogic.Poi poi(long id,double lat,double lon){return new NarrationLogic.Poi(id,"Lieu",lat,lon,"",9000);}
    private static Countdown.Next in(long id,double s){return new Countdown.Next(poi(id,47,2),s,false);}
    @Test public void goesDownSmoothlyDespiteSmallCorrections() {
        Countdown c=new Countdown();
        assertEquals("4:32",c.show(in(1,272),0));
        assertEquals("4:31",c.show(in(1,275),1000));
        assertEquals("4:22",c.show(in(1,258),10_000));
        assertEquals("6:40",c.show(in(1,400),11_000)); // bouchon : vraie correction
        assertEquals("0:30",c.show(in(2,30),12_000));  // autre lieu
        assertEquals("Dans un instant",c.show(in(2,0),41_000));
    }
    @Test public void staysSilentWhenUnknown() {
        Countdown c=new Countdown();
        assertEquals("",c.show(null,0));assertEquals("",c.show(in(1,Double.NaN),0));
    }
    @Test public void soonestWinsAndUnknownComesLast() {
        Countdown.Next a=in(1,50),b=in(2,20),u=in(3,Double.NaN);
        assertSame(b,Countdown.Next.sooner(a,b));assertSame(a,Countdown.Next.sooner(u,a));assertSame(a,Countdown.Next.sooner(a,u));assertSame(a,Countdown.Next.sooner(null,a));
    }
    @Test public void travelTimeFollowsTheTriggerRule() {
        // 11,1 km plein nord à 30 m/s.
        double t=NarrationLogic.secondsTo(poi(1,47.1,2),47,2,0,30);
        assertEquals((11119.5-NarrationLogic.triggerDistance(30))/30,t,2);
        assertTrue(Double.isInfinite(NarrationLogic.secondsTo(poi(1,47.1,2),47,2,180,30)));
        assertTrue(Double.isInfinite(NarrationLogic.secondsTo(poi(1,47.1,2.2),47,2,0,30)));
        assertTrue(Double.isNaN(NarrationLogic.secondsTo(poi(1,47.1,2),47,2,0,0)));
        assertEquals(0,NarrationLogic.secondsTo(poi(1,47.001,2),47,2,0,0),0);
    }
}
