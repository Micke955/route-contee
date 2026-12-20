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
        Trip(String from,String to,double meters,long savedAt,List<NarrationLogic.Poi> places) {
            this.from=from;this.to=to;this.meters=meters;this.savedAt=savedAt;
            this.places=Collections.unmodifiableList(new ArrayList<>(places));
        }
        String summary() {return from+" → "+to+"\n"+Math.round(meters/1000)+" km · "+places.size()+" lieux téléchargés";}
    }
    private static boolean loaded;
    private static Trip cached;
    private TripStore() { }
    private static AtomicFile file(Context c) {return new AtomicFile(new File(c.getFilesDir(),"prepared-trip.json"));}
    static synchronized Trip load(Context c) {
        if(loaded)return cached;
        try {
            JSONObject o=new JSONObject(new String(file(c).readFully(),StandardCharsets.UTF_8));
            if(o.getInt("version")!=1)throw new IOException("Format de trajet inconnu");
            List<NarrationLogic.Poi> places=new ArrayList<>();JSONArray a=o.getJSONArray("places");
            for(int i=0;i<a.length();i++) {
                JSONObject p=a.getJSONObject(i);
                places.add(new NarrationLogic.Poi(p.getLong("id"),p.getString("title"),p.getDouble("lat"),p.getDouble("lon"),p.getString("text"),p.getInt("length")));
            }
            cached=new Trip(o.getString("from"),o.getString("to"),o.getDouble("meters"),o.getLong("savedAt"),places);
        } catch(Exception e) {cached=null;}
        loaded=true;return cached;
    }
    static synchronized void save(Context c,Trip trip) throws Exception {
        JSONObject o=new JSONObject().put("version",1).put("from",trip.from).put("to",trip.to)
                .put("meters",trip.meters).put("savedAt",trip.savedAt);
        JSONArray a=new JSONArray();
        for(NarrationLogic.Poi p:trip.places) a.put(new JSONObject().put("id",p.id).put("title",p.title)
                .put("lat",p.lat).put("lon",p.lon).put("text",p.text).put("length",p.length));
        o.put("places",a);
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
