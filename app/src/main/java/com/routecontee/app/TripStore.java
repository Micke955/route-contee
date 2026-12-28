package com.routecontee.app;

import android.content.Context;
import android.util.AtomicFile;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

final class TripStore {
    static final class Trip {
        final String from,to;
        final double meters;
        final long savedAt;
        final List<NarrationLogic.Poi> places;
        final List<Municipality> communes;
        final int referenceCount;
        final long referenceDate;
        final String via,notice;
        final List<double[]> route;
        Trip(String from,String to,double meters,long savedAt,List<NarrationLogic.Poi> places) {
            this(from,to,meters,savedAt,places,Collections.emptyList(),0,0,"","");
        }
        Trip(String from,String to,double meters,long savedAt,List<NarrationLogic.Poi> places,List<Municipality> communes,
             int referenceCount,long referenceDate,String via,String notice) {
            this(from,to,meters,savedAt,places,communes,referenceCount,referenceDate,via,notice,Collections.emptyList());
        }
        Trip(String from,String to,double meters,long savedAt,List<NarrationLogic.Poi> places,List<Municipality> communes,
             int referenceCount,long referenceDate,String via,String notice,List<double[]> route) {
            this.from=from;this.to=to;this.meters=meters;this.savedAt=savedAt;
            this.route=Collections.unmodifiableList(new ArrayList<>(route));
            this.communes=Collections.unmodifiableList(new ArrayList<>(communes));
            this.referenceCount=referenceCount;this.referenceDate=referenceDate;this.via=via;this.notice=notice;
            this.places=Collections.unmodifiableList(new ArrayList<>(places));
        }
        String summary() {return from+" → "+to+(via.isEmpty()?"":"\nVia "+via)+"\n"+Math.round(meters/1000)+" km · "+places.size()+" récits téléchargés"+(referenceCount>0?"\n"+communes.size()+" communes repérées près du trajet":"")+(notice.isEmpty()?"":"\n"+notice);}
    }
    private static boolean loaded;
    private static Trip cached;
    private TripStore() { }
    private static AtomicFile file(Context c) {return new AtomicFile(new File(c.getFilesDir(),"prepared-trip.json"));}
    static synchronized Trip load(Context c) {
        if(loaded)return cached;
        try {
            JSONObject o=new JSONObject(new String(file(c).readFully(),StandardCharsets.UTF_8));
            if(o.getInt("version")<1 || o.getInt("version")>2)throw new IOException("Format de trajet inconnu");
            List<NarrationLogic.Poi> places=new ArrayList<>();JSONArray a=o.getJSONArray("places");
            for(int i=0;i<a.length();i++) {
                JSONObject p=a.getJSONObject(i);
                places.add(new NarrationLogic.Poi(p.getLong("id"),p.getString("title"),p.getDouble("lat"),p.getDouble("lon"),p.getString("text"),p.getInt("length")));
            }
            List<Municipality> communes=new ArrayList<>();JSONArray towns=o.optJSONArray("communes");
            if(towns!=null)for(int i=0;i<towns.length();i++) {
                JSONObject entry=towns.getJSONObject(i);
                Municipality town=new Municipality(entry.getString("code"),entry.getString("name"),entry.getString("department"),entry.getDouble("lat"),entry.getDouble("lon"));
                town.articleId=entry.optLong("articleId");communes.add(town);
            }
            List<double[]> route=new ArrayList<>();
            JSONArray line=o.optJSONArray("route");
            if(line!=null && line.length()<=100000)for(int i=0;i<line.length();i++){
                JSONArray pt=line.getJSONArray(i);double lat=pt.getDouble(0),lon=pt.getDouble(1);
                if(Double.isFinite(lat) && Double.isFinite(lon) && Math.abs(lat)<=90 && Math.abs(lon)<=180)route.add(new double[]{lat,lon});
            }
            cached=new Trip(o.getString("from"),o.getString("to"),o.getDouble("meters"),o.getLong("savedAt"),places,communes,
                    o.optInt("referenceCount"),o.optLong("referenceDate"),o.optString("via"),o.optString("notice"),route);
        } catch(Exception e) {cached=null;}
        loaded=true;return cached;
    }
    static synchronized void save(Context c,Trip trip) throws Exception {
        JSONObject o=new JSONObject().put("version",2).put("from",trip.from).put("to",trip.to)
                .put("meters",trip.meters).put("savedAt",trip.savedAt);
        JSONArray a=new JSONArray();
        for(NarrationLogic.Poi p:trip.places) a.put(new JSONObject().put("id",p.id).put("title",p.title)
                .put("lat",p.lat).put("lon",p.lon).put("text",p.text).put("length",p.length));
        o.put("places",a).put("referenceCount",trip.referenceCount).put("referenceDate",trip.referenceDate).put("via",trip.via).put("notice",trip.notice);
        JSONArray towns=new JSONArray();
        for(Municipality town:trip.communes)towns.put(new JSONObject().put("code",town.code).put("name",town.name).put("department",town.department)
                .put("lat",town.lat).put("lon",town.lon).put("articleId",town.articleId));
        o.put("communes",towns);
        JSONArray route=new JSONArray();
        for(double[] pt:trip.route)route.put(new JSONArray().put(pt[0]).put(pt[1]));
        o.put("route",route);
        AtomicFile target=file(c);FileOutputStream stream=null;
        try {
            stream=target.startWrite();stream.write(o.toString().getBytes(StandardCharsets.UTF_8));
            target.finishWrite(stream);cached=trip;loaded=true;
        } catch(Exception e){if(stream!=null)target.failWrite(stream);throw e;}
    }
    static synchronized void clear(Context c) {file(c).delete();cached=null;loaded=true;setEnabled(c,false);}
    static boolean enabled(Context c) {return c.getSharedPreferences("trip-options",0).getBoolean("enabled",false);}
    static boolean offlineOnly(Context c) {return c.getSharedPreferences("trip-options",0).getBoolean("offline",false);}
    static void setEnabled(Context c,boolean v) {c.getSharedPreferences("trip-options",0).edit().putBoolean("enabled",v).apply();}
    static void setOfflineOnly(Context c,boolean v) {c.getSharedPreferences("trip-options",0).edit().putBoolean("offline",v).apply();}
}
