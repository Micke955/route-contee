package com.routecontee.app;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class QwenPlanTest {
    private NarrationLogic.Poi point(long id,double lat,double lon){return new NarrationLogic.Poi(id,"Commune "+id,lat,lon,"Un lieu historique.",10000);}
    @Test public void initialLeadIsFiveMinutes(){assertEquals(300,new QwenPlan(0).secondsAhead(),0);}
    @Test public void tooLatePlaceDoesNotStarveFutureGeneration(){QwenPlan p=new QwenPlan(0);assertFalse(p.canPrepare(point(1,46.01,2),46,2,0,36,false));assertTrue(p.canPrepare(point(2,46.1,2),46,2,0,36,false));}
    @Test public void stoppedCarCanPrepareNearbyStory(){assertTrue(new QwenPlan(5000).canPrepare(point(1,46.001,2),46,2,Double.NaN,0,false));}
    @Test public void slowGenerationAndSimulationRequireMoreDistance(){QwenPlan p=new QwenPlan(5000);NarrationLogic.Poi poi=point(1,46.1,2);assertTrue(p.canPrepare(poi,46,2,0,36,false));assertFalse(p.canPrepare(poi,46,2,0,36,true));}
    @Test public void slowGenerationIncreasesLead(){QwenPlan p=new QwenPlan(0);p.observe(700,400000);assertEquals(690,p.secondsAhead(),0.01);}
    @Test public void leadIsBounded(){assertEquals(1800,new QwenPlan(100000).secondsAhead(),0);assertEquals(300,new QwenPlan(Double.NaN).secondsAhead(),0);}
    @Test public void invalidMeasurementDoesNotChangePlan(){QwenPlan p=new QwenPlan(500);p.observe(0,100);p.observe(100,0);assertEquals(500,p.rate(),0);}
    @Test public void slowingPhoneTakesEffectImmediately(){QwenPlan p=new QwenPlan(100);p.observe(100,100000);assertEquals(1000,p.rate(),0);}
    @Test public void simulationUsesActualTripleTravelSpeed(){assertEquals(108.333,QwenPlan.travelSpeed(130/3.6,true),0.001);}
    @Test public void upcomingHasForwardDistanceOrderAndSkipsBehind(){
        QwenPlan p=new QwenPlan(0);NarrationLogic.Poi near=point(1,46.01,2),far=point(2,46.08,2),behind=point(3,45.98,2),distant=point(4,46.5,2);
        List<NarrationLogic.Poi> result=p.upcoming(Arrays.asList(far,behind,near,distant),46,2,0,36,false);
        assertEquals(Arrays.asList(near,far),result);
    }
    @Test public void unknownHeadingOnlyPreparesVeryNearPlaces(){QwenPlan p=new QwenPlan(0);assertEquals(1,p.upcoming(Arrays.asList(point(1,46.001,2),point(2,46.05,2)),46,2,Double.NaN,36,false).size());}
    @Test public void fragmentsChosenFromCurrentSideAndDistance(){
        NarrationLogic.Poi p=point(1,46,2);
        assertEquals(Arrays.asList("Sur votre droite.","À environ 3 kilomètres."),QwenPlan.introParts(new NarrationLogic.Choice(p,3100,60),true));
        assertEquals(Arrays.asList("Sur votre gauche.","À environ un kilomètre."),QwenPlan.introParts(new NarrationLogic.Choice(p,1200,-60),true));
        assertEquals(Arrays.asList("Droit devant.","À environ 2 kilomètres."),QwenPlan.introParts(new NarrationLogic.Choice(p,2000,5),true));
    }
    @Test public void nearOrUnknownHeadingAvoidsStaleDirection(){NarrationLogic.Poi p=point(1,46,2);assertEquals(Collections.singletonList("Tout près d'ici."),QwenPlan.introParts(new NarrationLogic.Choice(p,400,60),true));assertEquals(Collections.singletonList("Tout près d'ici."),QwenPlan.introParts(new NarrationLogic.Choice(p,3000,60),false));}
}
