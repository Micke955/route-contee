package com.routecontee.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class AtlasCameraTest {
    @Test public void zoomWiderAtHighSpeed(){
        assertTrue(AtlasCamera.zoomForSpeed(5)>AtlasCamera.zoomForSpeed(20));
        assertTrue(AtlasCamera.zoomForSpeed(20)>AtlasCamera.zoomForSpeed(36));
        assertEquals(AtlasCamera.zoomForSpeed(0),AtlasCamera.zoomForSpeed(-3),1e-10);
        assertTrue(Double.isFinite(AtlasCamera.zoomForSpeed(Double.NaN)));
    }
    @Test public void autoZoomContinuousAndBounded(){
        double prior=18;
        for(int i=0;i<60;i++){
            double z=AtlasCamera.zoomForSpeed(i);
            assertTrue(z>=AtlasCamera.MIN_ZOOM&&z<=AtlasCamera.MAX_ZOOM);
            assertTrue(z<=prior&&prior-z<3);
            prior=z;
        }
    }
    @Test public void shortestRotationAcrossNorth(){
        assertEquals(20,AtlasCamera.angleDelta(350,10),1e-10);
        assertEquals(-20,AtlasCamera.angleDelta(10,350),1e-10);
        assertEquals(10,AtlasCamera.wrapAngle(370),1e-10);
    }
    @Test public void eastIsUpWhenHeadingEast(){
        assertEquals(0,AtlasCamera.screenDx(3,0,0,1),1e-10);
        assertEquals(-3,AtlasCamera.screenDy(3,0,0,1),1e-10);
    }
    @Test public void rotationRoundTrip(){
        double a=Math.toRadians(127),cos=Math.cos(a),sin=Math.sin(a);
        double sx=AtlasCamera.screenDx(8,-5,cos,sin),sy=AtlasCamera.screenDy(8,-5,cos,sin);
        assertEquals(8,AtlasCamera.worldDx(sx,sy,cos,sin),1e-10);
        assertEquals(-5,AtlasCamera.worldDy(sx,sy,cos,sin),1e-10);
    }
    @Test public void pinchKeepsGeographicPointUnderFingers(){
        double a=Math.toRadians(63),cos=Math.cos(a),sin=Math.sin(a),s=100000;
        double[] focus=AtlasCamera.worldAt(.497,.352,110,-75,s,cos,sin);
        double[] center=AtlasCamera.centerFor(focus[0],focus[1],115,-70,s*2,cos,sin);
        double[] after=AtlasCamera.worldAt(center[0],center[1],115,-70,s*2,cos,sin);
        assertArrayEquals(focus,after,1e-10);
    }
    @Test public void carAnchoredBelowCenterEvenWhenMapRotates(){
        double a=Math.toRadians(90),cos=Math.cos(a),sin=Math.sin(a),s=100000;
        double[] center=AtlasCamera.centerFor(.49,.35,0,80,s,cos,sin);
        assertEquals(0,AtlasCamera.screenDx(AtlasProjection.relativeX(.49,center[0]),.35-center[1],cos,sin)*s,1e-8);
        assertEquals(80,AtlasCamera.screenDy(AtlasProjection.relativeX(.49,center[0]),.35-center[1],cos,sin)*s,1e-8);
    }
    @Test public void tileZoomUsesHysteresisAndCapsData(){
        assertEquals(13,AtlasCamera.tileZoom(13.71,13));
        assertEquals(14,AtlasCamera.tileZoom(13.90,13));
        assertEquals(14,AtlasCamera.tileZoom(13.65,14));
        assertEquals(13,AtlasCamera.tileZoom(13.5,14));
        assertEquals(14,AtlasCamera.tileZoom(17,14));
    }
    @Test public void smoothZoomDoesNotOvershoot(){
        double step=AtlasCamera.smooth(15,13,16,260);
        assertTrue(step<15&&step>13);
        assertEquals(15,AtlasCamera.smooth(15,13,0,260),1e-10);
    }
    @Test public void scaleHasReadableRoundValue(){
        assertEquals(100,AtlasCamera.niceScale(187),1e-10);
        assertEquals(500,AtlasCamera.niceScale(850),1e-10);
        assertEquals(2000,AtlasCamera.niceScale(2300),1e-10);
        assertTrue(AtlasCamera.metersPerPixel(46,10000000)<AtlasCamera.metersPerPixel(0,10000000));
    }
}
