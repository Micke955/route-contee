package com.routecontee.app;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class SimulationPlaylistTest {
    private NarrationLogic.Poi p(long id,double lat,double lon){return new NarrationLogic.Poi(id,"Lieu",lat,lon,"Un lieu intéressant.",10000);}
    private SimulationPlaylist list(){return new SimulationPlaylist(Arrays.asList(new double[]{46,2},new double[]{47,2},new double[]{47,3}));}
    @Test public void followsRoadRatherThanInputOrder(){SimulationPlaylist l=list();NarrationLogic.Poi a=p(1,46.2,2),b=p(2,46.8,2),c=p(3,47,2.5);l.add(Arrays.asList(c,b,a));assertSame(a,l.peek());l.advance();assertSame(b,l.peek());l.advance();assertSame(c,l.peek());}
    @Test public void waitingDoesNotAdvancePlaylist(){SimulationPlaylist l=list();NarrationLogic.Poi a=p(1,46.2,2);l.add(List.of(a));for(int i=0;i<1000;i++)assertSame(a,l.peek());assertEquals(1,l.size());}
    @Test public void deduplicatesAcrossSearchWindows(){SimulationPlaylist l=list();NarrationLogic.Poi a=p(1,46.2,2);l.add(Arrays.asList(a,a));l.advance();l.add(List.of(a));assertNull(l.peek());}
    @Test public void excludesPlacesFarFromRoad(){SimulationPlaylist l=list();l.add(List.of(p(1,46.5,4)));assertNull(l.peek());}
    @Test public void laterSearchDoesNotGoBackwards(){SimulationPlaylist l=list();l.add(List.of(p(2,46.8,2)));l.advance();l.add(Arrays.asList(p(1,46.2,2),p(3,47,2.5)));assertEquals(3,l.peek().id);}
    @Test public void emptyPlaylistFinishesSafely(){SimulationPlaylist l=list();l.advance();assertNull(l.peek());assertEquals(0,l.size());}
}
