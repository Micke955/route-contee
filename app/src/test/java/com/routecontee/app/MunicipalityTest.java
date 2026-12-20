package com.routecontee.app;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class MunicipalityTest {
    private Municipality commune(String code,double lat,double lon){return new Municipality(code,"Village","Département",lat,lon);}
    @Test public void townsInsideCorridorAreKeptWithoutPopulationThreshold(){
        Municipality small=commune("01001",46.05,2.01),far=commune("02002",46.05,2.1);
        List<Municipality> out=Municipality.alongRoute(List.of(small,far),List.of(new double[]{46,2},new double[]{46.1,2}),4000);
        assertEquals(1,out.size());assertEquals("01001",out.get(0).code);
    }
    @Test public void inseeCodesKeepTheirLeadingZeroAndCorsicanPrefix(){
        Municipality a=commune("01001",46,2),b=commune("2A004",46.01,2);
        List<Municipality> out=Municipality.alongRoute(List.of(a,b),List.of(new double[]{46,2},new double[]{46.1,2}),4000);
        assertEquals(2,out.size());assertTrue(out.stream().anyMatch(c->c.code.equals("2A004")));
    }
    @Test public void repeatedSamplesDoNotDuplicateCommunes(){
        Municipality a=commune("01001",46,2);
        assertEquals(1,Municipality.alongRoute(List.of(a,a),List.of(new double[]{46,2},new double[]{46.1,2}),4000).size());
    }
    @Test public void negativeLongitudesAreIndexedCorrectly(){
        assertEquals(1,Municipality.alongRoute(List.of(commune("85001",46.05,-1.01)),List.of(new double[]{46,-1},new double[]{46.1,-1}),4000).size());
    }
    @Test public void townNearAnActualRoadBendIsNotLost(){
        List<double[]> route=List.of(new double[]{46,2},new double[]{46,2.2},new double[]{46.2,2.2});
        assertEquals(1,Municipality.alongRoute(List.of(commune("01001",46,2.19)),route,500).size());
    }
    @Test public void noRoadMeansNoReferencedTowns(){assertTrue(Municipality.alongRoute(List.of(commune("01001",46,2)),List.of(),4000).isEmpty());}
    @Test public void waypointCoordinatesUseLongitudeThenLatitudeAndPreserveOrder(){
        assertEquals("6.600000,46.100000;1.800000,46.200000;-1.000000,46.500000",RouteGeometry.routeCoordinates(List.of(new double[]{46.1,6.6},new double[]{46.2,1.8},new double[]{46.5,-1})));
    }
    @Test(expected=IllegalArgumentException.class) public void invalidWaypointIsRejected(){RouteGeometry.routeCoordinates(List.of(new double[]{Double.NaN,2},new double[]{46,2}));}
    @Test(expected=IllegalArgumentException.class) public void tooManyWaypointsAreRejected(){RouteGeometry.routeCoordinates(java.util.Collections.nCopies(9,new double[]{46,2}));}
    @Test public void narrationPauseChoicesRespectOriginalMinimum(){
        assertEquals(15000,NarrationLogic.pauseMillis(0));assertEquals(60000,NarrationLogic.pauseMillis(1));assertEquals(180000,NarrationLogic.pauseMillis(2));assertEquals(15000,NarrationLogic.pauseMillis(-1));
    }
}
