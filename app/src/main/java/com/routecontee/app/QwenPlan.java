package com.routecontee.app;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/** Timing and eligibility shared by automatic generation and its unit tests. */
public final class QwenPlan {
    private double millisPerCharacter;
    public QwenPlan(double measured) { millisPerCharacter=Double.isFinite(measured)?Math.max(0,measured):0; }
    public void observe(int characters,long millis) {
        if(characters<1 || millis<1)return;
        double sample=(double)millis/characters;
        millisPerCharacter=millisPerCharacter==0?sample:Math.max(sample,millisPerCharacter*0.8+sample*0.2);
    }
    public double rate(){return millisPerCharacter;}
    public double secondsAhead(){return Math.max(300,Math.min(1800,90+millisPerCharacter*700/1000*1.5));}
    public static double travelSpeed(double speed,boolean simulation){return Math.max(0,Double.isFinite(speed)?speed:0)*(simulation?3:1);}
    /** Do not spend the single worker on a place that will be passed before its audio is ready. */
    public boolean canPrepare(NarrationLogic.Poi p,double lat,double lon,double heading,double speed,boolean simulation) {
        double moving=travelSpeed(speed,simulation);
        if(moving<1)return true;
        if(Double.isNaN(heading))return false;
        double distance=NarrationLogic.distance(lat,lon,p.lat,p.lon);
        double relative=NarrationLogic.angleDiff(NarrationLogic.bearing(lat,lon,p.lat,p.lon),heading);
        double forward=distance*Math.cos(Math.toRadians(relative));
        double secondsUntilTrigger=(forward-NarrationLogic.triggerDistance(speed))/moving;
        double estimate=millisPerCharacter==0?60:15+p.text.length()*millisPerCharacter/1000*1.2;
        return secondsUntilTrigger>=estimate;
    }
    public List<NarrationLogic.Poi> upcoming(Collection<NarrationLogic.Poi> places,double lat,double lon,double heading,double speed,boolean simulation) {
        List<NarrationLogic.Poi> out=new ArrayList<>();
        double horizon=Math.max(4000,travelSpeed(speed,simulation)*secondsAhead()+NarrationLogic.triggerDistance(speed));
        for(NarrationLogic.Poi p:places) {
            double d=NarrationLogic.distance(lat,lon,p.lat,p.lon);
            if(d>horizon)continue;
            if(Double.isNaN(heading)){if(d>700)continue;}
            else if(Math.abs(NarrationLogic.angleDiff(NarrationLogic.bearing(lat,lon,p.lat,p.lon),heading))>=100 && d>=700)continue;
            out.add(p);
        }
        out.sort(Comparator.comparingDouble((NarrationLogic.Poi p)->NarrationLogic.distance(lat,lon,p.lat,p.lon))
                .thenComparing(Comparator.comparingInt((NarrationLogic.Poi p)->p.length).reversed()));
        return out;
    }
    /** Phrases « où regarder » calculées une seule fois par voix. */
    static final String[] INTROS={"Droit devant.","Sur votre droite.","Sur votre gauche.","À environ un kilomètre.","À environ 2 kilomètres.","À environ 3 kilomètres.","À environ 4 kilomètres.","Tout près d'ici."};
    /** Récits prêts d'avance : au-delà, on chaufferait le téléphone pour des lieux qu'on n'entendra pas. */
    static final int STOCK=4;
    /** Durée restante lisible, à partir des caractères à lire et du rythme mesuré. */
    static String remaining(long characters,double millisPerCharacter) {
        if(millisPerCharacter<=0)return "";
        long minutes=Math.max(1,Math.round(characters*millisPerCharacter/60000));
        return minutes<60?"environ "+minutes+" min":"environ "+minutes/60+" h"+(minutes%60==0?"":" "+(minutes%60<10?"0":"")+minutes%60);
    }
    /** Reusable Qwen fragments; the place name follows in the narrative itself. */
    public static List<String> introParts(NarrationLogic.Choice c,boolean knownHeading) {
        List<String> parts=new ArrayList<>();
        if(!knownHeading || c.distance<700){parts.add("Tout près d'ici.");return parts;}
        parts.add(Math.abs(c.relativeBearing)<25?"Droit devant.":c.relativeBearing>0?"Sur votre droite.":"Sur votre gauche.");
        long km=Math.round(c.distance/1000);
        parts.add(km<=1?"À environ un kilomètre.":"À environ "+Math.min(4,km)+" kilomètres.");
        return parts;
    }
}
