package com.routecontee.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class AtlasLocationTest {
    @Test public void cacheIsOnlyUsedIfRecentEnoughAndGeographicallyValid(){
        assertNotNull(AtlasLocation.cached(46.5,-1.2,50,5_000,false));
        assertNull(AtlasLocation.cached(91,-1.2,50,500,false));
        assertNull(AtlasLocation.cached(46.5,181,50,500,false));
        assertNull(AtlasLocation.cached(46.5,-1.2,Double.NaN,500,false));
        assertNull(AtlasLocation.cached(46.5,-1.2,50,-1,false));
        assertNull(AtlasLocation.cached(46.5,-1.2,50,AtlasLocation.MAX_CACHE_AGE+1,false));
        assertNull(AtlasLocation.cached(46.5,-1.2,60_000,500,true));
    }
    @Test public void approximateNetworkPositionIsExplicit(){
        AtlasLocation hint=AtlasLocation.cached(46.5,-1.2,1250,15_000,true);
        assertTrue(hint.approximate);
        assertEquals("Position approximative",hint.label());
    }
    @Test public void oldNetworkPositionIsNotDescribedAsCurrent(){
        AtlasLocation hint=AtlasLocation.cached(46.5,-1.2,1250,AtlasLocation.APPROX_AGE+1,true);
        assertFalse(hint.approximate);
        assertEquals("Dernière position connue",hint.label());
    }
    @Test public void preciseCacheIsNotDescribedAsLiveGps(){
        assertEquals("Dernière position connue",AtlasLocation.cached(46.5,-1.2,15,1000,false).label());
    }
    @Test public void inaccurateFreshGpsCanOrientMapWithoutBeingLive(){
        assertTrue(AtlasLocation.cached(46.5,-1.2,450,1000,false).approximate);
    }
    @Test public void broaderUncertaintyMeansBroaderMap(){
        AtlasLocation accurate=AtlasLocation.cached(46.5,-1.2,12,1000,false);
        AtlasLocation broad=AtlasLocation.cached(46.5,-1.2,1500,1000,true);
        assertTrue(accurate.zoom()>broad.zoom());
        assertTrue(broad.zoom()>=AtlasCamera.MIN_ZOOM);
        assertTrue(accurate.zoom()<=AtlasCamera.MAX_ZOOM);
    }
    @Test public void recentAndAccurateHintIsPreferred(){
        assertTrue(AtlasLocation.better(5000,15,6000,200));
        assertFalse(AtlasLocation.better(5000,200,6000,15));
        assertTrue(AtlasLocation.better(5000,1000,200000,15));
        assertFalse(AtlasLocation.better(200000,15,5000,1000));
    }
    @Test public void defaultViewIsAnOverviewNotADevicePosition(){
        assertEquals(46.6,AtlasLocation.DEFAULT_LAT,.001);
        assertEquals(2.4,AtlasLocation.DEFAULT_LON,.001);
        assertTrue(AtlasLocation.DEFAULT_ZOOM<8);
    }
}
