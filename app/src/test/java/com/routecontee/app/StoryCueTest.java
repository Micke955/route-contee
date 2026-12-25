package com.routecontee.app;
import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;
public class StoryCueTest {
    private static final List<double[]> ROUTE=Arrays.asList(SimulationRoute.MORILLON_SAINTE_HERMINE);
    private static NarrationLogic.Poi story(String start) throws Exception {
        for(NarrationLogic.Poi p:StoryTrailTest.stories())if(p.title.startsWith(start))return p;
        throw new AssertionError(start);
    }
    /** Relevé sur la carte : côté du lieu en allant de Morillon vers Sainte-Hermine. */
    @Test public void sidesMatchTheMapAndFlipOnTheWayBack() throws Exception {
        StoryTrail trail=new StoryTrail(ROUTE,StoryTrailTest.stories());
        String right="La chartreuse|Bonneville|Saint-Julien|Fort l'Écluse|Bellegarde|Oyonnax|Nantua|Mâcon|Cluny|Digoin|Moulins|Souvigny|La Dame|La Souterraine|Civaux|Sanxay|Nieul|Fontenay";
        String left="Cluses|La Roche-sur-Foron|Le Salève|Le lac de Sylans|Brou|La roche de Solutré|Charolles|Paray|Commentry|Montluçon|L'étang|Guéret et|Les loups|Nouaillé|Poitiers|Lusignan|Bougon|Niort|Le Marais|Maillezais";
        for(String s:right.split("\\|")){assertTrue(s,trail.onRight(story(s),1));assertFalse(s,trail.onRight(story(s),-1));}
        for(String s:left.split("\\|")){assertFalse(s,trail.onRight(story(s),1));assertTrue(s,trail.onRight(story(s),-1));}
    }
    @Test public void announcementFollowsTheCar() throws Exception {
        Map<Long,StoryCue> cues=SimulationStories.cues(SimulationStoriesTest.source());
        NarrationLogic.Poi rock=story("La roche de Solutré");
        List<double[]> road=RouteGeometry.sample(ROUTE,100);
        List<double[]> back=new ArrayList<>(road);Collections.reverse(back);
        assertTrue(first(road,rock,cues,2000).startsWith("Sur votre gauche, dans environ"));
        assertTrue(first(back,rock,cues,2000).startsWith("Sur votre droite, dans environ"));
        assertTrue(first(road,rock,cues,-2000).startsWith("Derrière vous, sur la gauche."));
    }
    private static String first(List<double[]> road,NarrationLogic.Poi p,Map<Long,StoryCue> cues,double ahead) throws Exception {
        int nearest=0;double best=1e9;
        for(int i=0;i<road.size();i++){double d=NarrationLogic.distance(road.get(i)[0],road.get(i)[1],p.lat,p.lon);if(d<best){best=d;nearest=i;}}
        StoryTrail trail=new StoryTrail(ROUTE,StoryTrailTest.stories());int stop=nearest-(int)(ahead/100);
        for(int i=stop-20;i<=stop;i++)trail.moveTo(road.get(i)[0],road.get(i)[1]);
        return String.join(" ",trail.announce(p,cues.get(p.id),0));
    }
    @Test public void sentences() {
        StoryCue side=new StoryCue(StoryCue.Mode.COTE,"X.");
        assertEquals(Arrays.asList("Sur votre droite, dans environ deux kilomètres.","X."),side.sentences(true,2200));
        assertEquals(Arrays.asList("C'est par ici, sur votre gauche.","X."),side.sentences(false,-100));
        assertEquals("Sur votre droite, dans environ quatre kilomètres.",side.sentences(true,9000).get(0));
        assertEquals("Droit devant, dans environ un kilomètre.",StoryCue.position(StoryCue.Mode.TRAVERSE,true,900));
        assertEquals(Collections.singletonList("X."),new StoryCue(StoryCue.Mode.LIBRE,"X.").sentences(true,0));
        assertEquals(18,StoryCue.allPositions().size());
    }
}
