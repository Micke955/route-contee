package com.routecontee.app;

import org.junit.Test;
import java.util.ArrayList;
import java.util.List;
import static org.junit.Assert.*;

public class RouteGeometryTest {
    private double[] north(double meters) {return NarrationLogic.project(49,2,0,meters);}
    @Test public void samplesAccumulateDistanceAcrossShortSegments() {
        List<double[]> route=new ArrayList<>();
        for(int i=0;i<=20;i++)route.add(north(i*1000));
        List<double[]> samples=RouteGeometry.sample(route,8000);
        assertEquals(4,samples.size());
        assertEquals(8000,NarrationLogic.distance(49,2,samples.get(1)[0],samples.get(1)[1]),2);
        assertEquals(16000,NarrationLogic.distance(49,2,samples.get(2)[0],samples.get(2)[1]),2);
        assertEquals(20000,NarrationLogic.distance(49,2,samples.get(3)[0],samples.get(3)[1]),2);
    }
    @Test public void includesBothEndsOfShortRoute() {
        List<double[]> samples=RouteGeometry.sample(List.of(north(0),north(1000)),8000);
        assertEquals(2,samples.size());
        assertEquals(north(1000)[0],samples.get(1)[0],1e-9);
    }
    @Test public void duplicatesDoNotBreakSampling() {
        List<double[]> samples=RouteGeometry.sample(List.of(north(0),north(0),north(8000)),8000);
        assertEquals(2,samples.size());
    }
    @Test public void roadBendsAreUsedInsteadOfEndpointChord() {
        List<double[]> road=List.of(new double[]{49,2},new double[]{49,2.1},new double[]{49.1,2.1});
        assertEquals(0,RouteGeometry.distanceToRoute(49,2.05,road),0.01);
        assertTrue(RouteGeometry.distanceToRoute(49.05,2.05,road)>3000);
    }
    @Test public void corridorIncludesNearbyPlacesAndRejectsFarPlaces() {
        List<double[]> road=List.of(north(0),north(20000));
        double[] middle=north(10000);
        double[] near=NarrationLogic.project(middle[0],middle[1],90,3000);
        double[] far=NarrationLogic.project(middle[0],middle[1],90,5000);
        assertTrue(RouteGeometry.distanceToRoute(near[0],near[1],road)<4000);
        assertTrue(RouteGeometry.distanceToRoute(far[0],far[1],road)>4000);
    }
    @Test public void distanceIsToFiniteSegmentsNotInfiniteLines() {
        List<double[]> road=List.of(north(0),north(1000));
        double[] beyond=north(5000);
        assertEquals(4000,RouteGeometry.distanceToRoute(beyond[0],beyond[1],road),5);
    }
    @Test public void emptyRouteAndSinglePointAreHandled() {
        assertTrue(RouteGeometry.sample(List.of(),8000).isEmpty());
        assertTrue(Double.isInfinite(RouteGeometry.distanceToRoute(49,2,List.of())));
        assertEquals(1000,RouteGeometry.distanceToRoute(north(1000)[0],2,List.of(north(0))),2);
    }
    @Test(expected=IllegalArgumentException.class) public void invalidSpacingIsRejected() {
        RouteGeometry.sample(List.of(north(0)),0);
    }
}
