package com.routecontee.app;

import java.util.*;

/** A route-ordered playlist, independent of speed, clock time and generation latency. */
public final class SimulationPlaylist {
    private static final class Entry {
        final NarrationLogic.Poi place;final double progress;
        Entry(NarrationLogic.Poi place,double progress){this.place=place;this.progress=progress;}
    }
    private final List<double[]> route;
    private final List<Entry> entries=new ArrayList<>();
    private final Set<Long> seen=new HashSet<>();
    private double playedProgress=-1;
    public SimulationPlaylist(List<double[]> route){this.route=new ArrayList<>(route);}
    /** Récits déjà classés : l'ordre donné est conservé, sans filtre de distance. */
    public static SimulationPlaylist ordered(List<NarrationLogic.Poi> places) {
        SimulationPlaylist list=new SimulationPlaylist(Collections.emptyList());
        for(NarrationLogic.Poi p:places)if(list.seen.add(p.id))list.entries.add(new Entry(p,list.entries.size()));
        return list;
    }
    public void add(Collection<NarrationLogic.Poi> places) {
        for(NarrationLogic.Poi p:places) {
            if(seen.contains(p.id) || RouteGeometry.distanceToRoute(p.lat,p.lon,route)>4000)continue;
            double progress=progress(p.lat,p.lon);
            if(progress+1<playedProgress)continue;
            seen.add(p.id);entries.add(new Entry(p,progress));
        }
        entries.sort(Comparator.comparingDouble((Entry e)->e.progress).thenComparingLong(e->e.place.id));
    }
    public NarrationLogic.Poi peek(){return entries.isEmpty()?null:entries.get(0).place;}
    public void advance(){if(!entries.isEmpty()){playedProgress=entries.get(0).progress;entries.remove(0);}}
    public void remove(long id){entries.removeIf(e->e.place.id==id);}
    public int size(){return entries.size();}
    private double progress(double lat,double lon) {
        double best=Double.POSITIVE_INFINITY,result=0,done=0;
        double sx=111195*Math.cos(Math.toRadians(lat)),sy=111195;
        for(int i=1;i<route.size();i++) {
            double[] a=route.get(i-1),b=route.get(i);
            double ax=(a[1]-lon)*sx,ay=(a[0]-lat)*sy,dx=(b[1]-a[1])*sx,dy=(b[0]-a[0])*sy;
            double den=dx*dx+dy*dy,t=den==0?0:Math.max(0,Math.min(1,-(ax*dx+ay*dy)/den));
            double d=Math.hypot(ax+t*dx,ay+t*dy),length=NarrationLogic.distance(a[0],a[1],b[0],b[1]);
            if(d<best){best=d;result=done+t*length;}done+=length;
        }
        return result;
    }
}
