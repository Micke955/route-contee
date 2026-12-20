package com.routecontee.app;

import java.util.ArrayList;
import java.util.List;

/** Route coordinates are always [latitude, longitude], in metres for distances. */
public final class RouteGeometry {
    private RouteGeometry() { }
    public static List<double[]> sample(List<double[]> route, double spacing) {
        if (spacing <= 0 || !Double.isFinite(spacing)) throw new IllegalArgumentException("spacing");
        List<double[]> out = new ArrayList<>();
        if (route.isEmpty()) return out;
        out.add(route.get(0).clone());
        double remaining = spacing;
        for (int i=1;i<route.size();i++) {
            double[] a=route.get(i-1), b=route.get(i);
            double length=NarrationLogic.distance(a[0],a[1],b[0],b[1]);
            if (length < 0.001) continue;
            double used=0;
            while (length-used >= remaining) {
                used+=remaining;
                double f=used/length;
                out.add(new double[]{a[0]+(b[0]-a[0])*f,a[1]+(b[1]-a[1])*f});
                remaining=spacing;
            }
            remaining-=length-used;
        }
        double[] end=route.get(route.size()-1), last=out.get(out.size()-1);
        if (NarrationLogic.distance(end[0],end[1],last[0],last[1])>1) out.add(end.clone());
        return out;
    }
    /** Local tangent-plane approximation for short road segments. */
    public static double distanceToRoute(double lat,double lon,List<double[]> route) {
        if (route.isEmpty()) return Double.POSITIVE_INFINITY;
        if (route.size()==1) return NarrationLogic.distance(lat,lon,route.get(0)[0],route.get(0)[1]);
        double scaleX=111195*Math.cos(Math.toRadians(lat)), scaleY=111195;
        double best=Double.POSITIVE_INFINITY;
        for(int i=1;i<route.size();i++) {
            double[] a=route.get(i-1), b=route.get(i);
            double ax=(a[1]-lon)*scaleX, ay=(a[0]-lat)*scaleY;
            double bx=(b[1]-lon)*scaleX, by=(b[0]-lat)*scaleY;
            double dx=bx-ax,dy=by-ay,den=dx*dx+dy*dy;
            double t=den==0?0:Math.max(0,Math.min(1,-(ax*dx+ay*dy)/den));
            best=Math.min(best,Math.hypot(ax+t*dx,ay+t*dy));
        }
        return best;
    }

    public static String routeCoordinates(List<double[]> stops) {
        if(stops.size()<2 || stops.size()>8)throw new IllegalArgumentException("Entre deux et huit points sont nécessaires");
        StringBuilder text=new StringBuilder();
        for(double[] p:stops) {
            if(p.length!=2 || !Double.isFinite(p[0]) || !Double.isFinite(p[1]) || Math.abs(p[0])>90 || Math.abs(p[1])>180)
                throw new IllegalArgumentException("Coordonnées invalides");
            if(text.length()>0)text.append(';');
            text.append(String.format(java.util.Locale.US,"%.6f,%.6f",p[1],p[0]));
        }
        return text.toString();
    }
}
