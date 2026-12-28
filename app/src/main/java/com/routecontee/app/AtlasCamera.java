package com.routecontee.app;

/** Géométrie du suivi GPS, indépendante d'Android pour être testée. */
final class AtlasCamera {
    static final double MIN_ZOOM=4,MAX_ZOOM=17;
    private AtlasCamera(){}
    static double clamp(double v,double a,double b){return Math.max(a,Math.min(b,v));}
    static double zoomForSpeed(double mps){
        if(!Double.isFinite(mps))return 15.6;
        double kmh=clamp(mps*3.6,0,180);
        // Plus la voiture roule vite, plus les environs visibles doivent être vastes.
        double[] limits={0,12,35,55,80,110,130,180};
        double[] zooms={15.9,15.9,15.5,15.1,14.7,14.2,13.8,13.5};
        for(int i=1;i<limits.length;i++)if(kmh<=limits[i]){
            double t=(kmh-limits[i-1])/(limits[i]-limits[i-1]);
            return zooms[i-1]+t*(zooms[i]-zooms[i-1]);
        }
        return zooms[zooms.length-1];
    }
    static double wrapAngle(double deg){return ((deg%360)+360)%360;}
    static double angleDelta(double from,double to){return ((wrapAngle(to)-wrapAngle(from)+540)%360)-180;}
    static double smooth(double from,double target,double elapsedMs,double timeConstant){
        return from+(target-from)*(1-Math.exp(-Math.max(0,elapsedMs)/timeConstant));
    }
    static double screenDx(double dx,double dy,double cos,double sin){return dx*cos+dy*sin;}
    static double screenDy(double dx,double dy,double cos,double sin){return -dx*sin+dy*cos;}
    static double worldDx(double dx,double dy,double cos,double sin){return dx*cos-dy*sin;}
    static double worldDy(double dx,double dy,double cos,double sin){return dx*sin+dy*cos;}
    /** Centre qui place un point du monde à une certaine position à l'écran. */
    static double[] centerFor(double worldX,double worldY,double dx,double dy,double scale,double cos,double sin){
        return new double[]{AtlasProjection.wrap(worldX-worldDx(dx,dy,cos,sin)/scale),
                clamp(worldY-worldDy(dx,dy,cos,sin)/scale,0,1)};
    }
    static double[] worldAt(double cx,double cy,double dx,double dy,double scale,double cos,double sin){
        return new double[]{AtlasProjection.wrap(cx+worldDx(dx,dy,cos,sin)/scale),
                clamp(cy+worldDy(dx,dy,cos,sin)/scale,0,1)};
    }
    /** Hystérésis : ne recharge pas les deux niveaux à chaque variation minime de vitesse. */
    static int tileZoom(double zoom,int previous){
        int target=(int)clamp(Math.floor(zoom+.30),0,14);
        if(previous<0||zoom>=previous+.85||zoom<previous-.40)return target;
        return previous;
    }
    static double metersPerPixel(double latitude,double worldPixels){
        return 40_075_016.686*Math.cos(Math.toRadians(latitude))/worldPixels;
    }
    static double niceScale(double maxMeters){
        if(!Double.isFinite(maxMeters)||maxMeters<=0)return 0;
        double magnitude=Math.pow(10,Math.floor(Math.log10(maxMeters)));
        double n=maxMeters/magnitude;
        return magnitude*(n>=5?5:n>=2?2:1);
    }
}
