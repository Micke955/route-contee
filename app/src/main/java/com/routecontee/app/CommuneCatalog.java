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
import java.util.List;

final class CommuneCatalog {
    static final String SOURCE="https://geo.api.gouv.fr/communes?fields=nom,code,codeDepartement,centre,departement&format=json";
    static final class Catalog {
        final List<Municipality> entries;
        final long fetchedAt;
        Catalog(List<Municipality> entries,long fetchedAt){this.entries=entries;this.fetchedAt=fetchedAt;}
    }
    private CommuneCatalog() { }
    static Catalog load(Context context) throws Exception {
        AtomicFile file=new AtomicFile(new File(context.getFilesDir(),"france-communes.json"));
        JSONObject cached=null;
        try{cached=new JSONObject(new String(file.readFully(),StandardCharsets.UTF_8));}catch(Exception ignored){}
        long now=System.currentTimeMillis();
        if(cached!=null && now-cached.optLong("fetchedAt")<30L*24*3600000 && now>=cached.optLong("fetchedAt"))
            return new Catalog(parse(cached.getJSONArray("entries")),cached.getLong("fetchedAt"));
        try {
            JSONArray entries=new JSONArray(NetClient.get(SOURCE));
            List<Municipality> parsed=parse(entries);
            if(parsed.size()<30000)throw new IOException("Référentiel des communes incomplet");
            byte[] data=new JSONObject().put("fetchedAt",now).put("entries",entries).toString().getBytes(StandardCharsets.UTF_8);
            FileOutputStream out=null;
            try{out=file.startWrite();out.write(data);file.finishWrite(out);}catch(Exception e){if(out!=null)file.failWrite(out);throw e;}
            return new Catalog(parsed,now);
        }catch(Exception e){
            if(Thread.currentThread().isInterrupted())throw e;
            if(cached!=null)return new Catalog(parse(cached.getJSONArray("entries")),cached.getLong("fetchedAt"));
            throw new IOException("Référentiel des communes indisponible. Réessayez avec du réseau.",e);
        }
    }
    static List<Municipality> parse(JSONArray a)throws Exception {
        List<Municipality> out=new ArrayList<>();
        for(int i=0;i<a.length();i++) {
            JSONObject c=a.getJSONObject(i),centre=c.optJSONObject("centre");
            JSONArray point=centre==null?null:centre.optJSONArray("coordinates");
            if(point==null || point.length()<2)continue;
            double lon=point.getDouble(0),lat=point.getDouble(1);
            if(!Double.isFinite(lat) || !Double.isFinite(lon) || Math.abs(lat)>90 || Math.abs(lon)>180)continue;
            JSONObject dept=c.optJSONObject("departement");
            out.add(new Municipality(c.getString("code"),c.getString("nom"),dept==null?c.optString("codeDepartement"):dept.optString("nom"),lat,lon));
        }
        return out;
    }
}
