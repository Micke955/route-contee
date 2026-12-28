package com.routecontee.app;

/** Projection Web Mercator des tuiles XYZ. Coordonnées normalisées à l'échelle du monde. */
final class AtlasProjection {
    static final double MAX_LAT = 85.05112878;
    private AtlasProjection() {}
    static double x(double lon) { return (lon+180.0)/360.0; }
    static double y(double lat) {
        double a=Math.toRadians(Math.max(-MAX_LAT,Math.min(MAX_LAT,lat)));
        return (1-Math.log(Math.tan(a)+1/Math.cos(a))/Math.PI)/2;
    }
    static double lon(double x) { return x*360-180; }
    static double lat(double y) { return Math.toDegrees(Math.atan(Math.sinh(Math.PI*(1-2*y)))); }
    static double wrap(double x) { return x-Math.floor(x); }
    static double relativeX(double x,double center) { double d=x-center;return d-Math.rint(d); }
    static int tile(double v,int z) { return Math.max(0,Math.min((1<<z)-1,(int)Math.floor(v*(1<<z)))); }
    static double worldPixels(double zoom,double tileDp) { return tileDp*Math.pow(2,zoom); }
}
