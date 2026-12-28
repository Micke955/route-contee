package com.routecontee.app;

/** Indication cartographique uniquement, jamais utilisée pour déclencher un récit. */
final class AtlasLocation {
    static final long MAX_CACHE_AGE=24*60*60*1000L;
    static final long APPROX_AGE=2*60*1000L;
    static final double MAX_ACCURACY=50_000;
    static final double DEFAULT_LAT=46.6,DEFAULT_LON=2.4,DEFAULT_ZOOM=5.1;
    final double lat,lon,accuracy;
    final boolean approximate;
    AtlasLocation(double lat,double lon,double accuracy,boolean approximate){
        this.lat=lat;this.lon=lon;this.accuracy=accuracy;this.approximate=approximate;
    }
    static boolean usable(double lat,double lon,double accuracy,long age){
        return Double.isFinite(lat)&&Double.isFinite(lon)&&Double.isFinite(accuracy)
                &&Math.abs(lat)<=90&&Math.abs(lon)<=180&&accuracy>=0&&accuracy<=MAX_ACCURACY
                &&age>=0&&age<=MAX_CACHE_AGE;
    }
    static AtlasLocation cached(double lat,double lon,double accuracy,long age,boolean network){
        if(!usable(lat,lon,accuracy,age))return null;
        return new AtlasLocation(lat,lon,accuracy,(network||accuracy>250)&&age<=APPROX_AGE);
    }
    /** Choix d'un cache initial : précision comparable, privilégier la position la plus récente. */
    static boolean better(long age,double accuracy,long previousAge,double previousAccuracy){
        if(previousAge<0)return true;
        if(Math.abs(age-previousAge)>APPROX_AGE)return age<previousAge;
        if(accuracy*1.5<previousAccuracy)return true;
        if(previousAccuracy*1.5<accuracy)return false;
        return age<previousAge;
    }
    double zoom(){
        double metres=Math.max(2.5,accuracy/38);
        double scale=40_075_016.686*Math.max(.1,Math.cos(Math.toRadians(lat)))/(256*metres);
        return AtlasCamera.clamp(Math.log(scale)/Math.log(2),7.2,15.4);
    }
    String label(){return approximate?"Position approximative":"Dernière position connue";}
}
