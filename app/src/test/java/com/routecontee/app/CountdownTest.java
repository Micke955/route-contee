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

    @Test public void noirmoutierIsNotAnnouncedFromLaRocheAtStartup() {
        double lat=46.66938,lon=-1.41872;
        NarrationLogic.Poi island=poi(91122,46.99226,-2.25828);
        assertNull(Countdown.Next.nearby(island,lat,lon,Double.NaN,0,0,false));
        // Même si le téléphone garde un cap, l'arrêt ne prédit pas un trajet.
        assertNull(Countdown.Next.nearby(island,lat,lon,300,0,0,false));
        // Un cap vers l'île ne fait pas entrer un lieu à 73 km dans les environs.
        double heading=NarrationLogic.bearing(lat,lon,island.lat,island.lon);
        assertNull(Countdown.Next.nearby(island,lat,lon,heading,25,0,false));
    }
    @Test public void noArbitraryNextWhenOnlyDistantAudioIsReady() {
        double lat=46.66938,lon=-1.41872;
        NarrationLogic.Poi[] ready={poi(91122,46.99226,-2.25828),poi(969289,47.00048,-2.24214)};
        Countdown.Next next=null;
        for(NarrationLogic.Poi p:ready) next=Countdown.Next.sooner(next,Countdown.Next.nearby(p,lat,lon,Double.NaN,0,0,false));
        assertNull(next);
    }
    @Test public void localStoryStillAppearsWithoutHeadingAtRest() {
        NarrationLogic.Poi town=poi(23979,46.66938,-1.41872);
        Countdown.Next next=Countdown.Next.nearby(town,46.670,-1.419,Double.NaN,0,15,false);
        assertNotNull(next);assertSame(town,next.poi);assertEquals(15,next.seconds,0);
    }
    @Test public void nearbyStoryNeedsAnApproachBeforeItCanBePredicted() {
        NarrationLogic.Poi ahead=poi(1,47.03,2);
        assertNull(Countdown.Next.nearby(ahead,47,2,Double.NaN,0,0,false));
        assertNull(Countdown.Next.nearby(ahead,47,2,0,0,0,false));
        assertNull(Countdown.Next.nearby(ahead,47,2,180,20,0,false));
        Countdown.Next next=Countdown.Next.nearby(ahead,47,2,0,20,0,false);
        assertNotNull(next);assertTrue(next.seconds>0);
    }
    @Test public void localVoiceMayStillBePreparingWithoutAnEstimate() {
        NarrationLogic.Poi town=poi(23979,46.66938,-1.41872);
        Countdown.Next next=Countdown.Next.nearby(town,46.670,-1.419,Double.NaN,0,Double.NaN,true);
        assertNotNull(next);assertTrue(next.preparing);assertTrue(Double.isNaN(next.seconds));
        assertEquals("",new Countdown().show(next,0));
    }
}
