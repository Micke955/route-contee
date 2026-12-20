package com.routecontee.app;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** An official commune reference is separate from a Wikipedia narrative. */
public final class Municipality {
    public final String code,name,department;
    public final double lat,lon;
    public long articleId;
    public Municipality(String code,String name,String department,double lat,double lon){
        this.code=code;this.name=name;this.department=department;this.lat=lat;this.lon=lon;
    }
    private static String cell(int lat,int lon){return lat+":"+lon;}
    public static List<Municipality> alongRoute(Collection<Municipality> all,List<double[]> route,double corridor) {
        if(corridor<=0 || !Double.isFinite(corridor))throw new IllegalArgumentException("corridor");
        Map<String,List<Municipality>> grid=new HashMap<>();
        for(Municipality c:all)grid.computeIfAbsent(cell((int)Math.floor(c.lat*10),(int)Math.floor(c.lon*10)),k->new ArrayList<>()).add(c);
        Map<String,Municipality> candidates=new LinkedHashMap<>();
        // Sample only for candidate discovery. Membership is checked against the full road line.
        for(double[] p:RouteGeometry.sample(route,1000)) {
            double latMargin=(corridor+1000)/111195,lonMargin=latMargin/Math.max(0.1,Math.cos(Math.toRadians(p[0])));
            for(int y=(int)Math.floor((p[0]-latMargin)*10);y<=(int)Math.floor((p[0]+latMargin)*10);y++)
                for(int x=(int)Math.floor((p[1]-lonMargin)*10);x<=(int)Math.floor((p[1]+lonMargin)*10);x++) {
                    List<Municipality> list=grid.get(cell(y,x));
                    if(list!=null)for(Municipality c:list)candidates.putIfAbsent(c.code,c);
                }
        }
        List<Municipality> out=new ArrayList<>();
        for(Municipality c:candidates.values())if(RouteGeometry.distanceToRoute(c.lat,c.lon,route)<=corridor)out.add(c);
        return out;
    }
}
