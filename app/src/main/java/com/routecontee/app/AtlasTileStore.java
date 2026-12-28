package com.routecontee.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.LruCache;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.GZIPInputStream;

/** Télécharge seulement les tuiles visibles, avec cache local borné et sans envoi du trajet. */
final class AtlasTileStore {
    private static final String BASE="https://tiles.openfreemap.org/planet/latest/";
    private static final long AGE=7L*24*60*60*1000,MAX_DISK=64L*1024*1024;
    private static final int MAX_REQUESTS=18;
    private final File cache;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newFixedThreadPool(2);
    private final LruCache<String,AtlasArt.Tile> memory=new LruCache<String,AtlasArt.Tile>(36*1024){
        @Override protected int sizeOf(String key,AtlasArt.Tile tile){return Math.max(1,tile.image.getAllocationByteCount()/1024);}
    };
    private final Set<String> pending=new HashSet<>();
    private final Map<String,Long> retry=new HashMap<>();
    private final Runnable changed;
    private boolean closed;
    final AtlasArt.Symbols symbols;
    AtlasTileStore(Context context,Runnable changed){
        cache=new File(context.getCacheDir(),"atlas-v1");this.changed=changed;
        AtlasArt.Symbols art=null;
        try(InputStream in=context.getAssets().open("atlas-symboles.png")){
            Bitmap sheet=BitmapFactory.decodeStream(in);
            if(sheet!=null)art=new AtlasArt.Symbols(sheet);
        }catch(IOException|RuntimeException ignored){}
        symbols=art;
    }
    private String key(int z,int x,int y){return z+"-"+x+"-"+y;}
    AtlasArt.Tile cached(int z,int x,int y){return memory.get(key(z,x,y));}
    boolean loading(){return !pending.isEmpty();}
    AtlasArt.Tile obtain(int z,int x,int y){
        String key=key(z,x,y);AtlasArt.Tile ready=memory.get(key);
        if(ready!=null||closed||pending.contains(key)||pending.size()>=MAX_REQUESTS)return ready;
        Long next=retry.get(key);if(next!=null&&next>SystemClock.elapsedRealtime())return null;
        pending.add(key);
        worker.execute(()->{
            AtlasArt.Tile tile=null;
            try{
                byte[] raw=bytes(z,x,y,key);
                if(!Thread.currentThread().isInterrupted())tile=AtlasArt.draw(AtlasVectorTile.read(unzip(raw)),z,x,y,symbols);
            }catch(IOException invalid){if(!Thread.currentThread().isInterrupted())new File(cache,key+".pbf").delete();}
            catch(RuntimeException ignored){}
            final AtlasArt.Tile result=tile;
            main.post(()->{
                if(closed)return;
                pending.remove(key);
                if(result!=null){memory.put(key,result);retry.remove(key);}
                else{
                    if(retry.size()>200)retry.clear();
                    retry.put(key,SystemClock.elapsedRealtime()+30_000);
                }
                changed.run();
            });
        });return null;
    }
    private byte[] bytes(int z,int x,int y,String key)throws IOException{
        File file=new File(cache,key+".pbf");
        if(file.isFile()&&System.currentTimeMillis()-file.lastModified()<AGE){
            try(FileInputStream in=new FileInputStream(file)){return read(in,AtlasVectorTile.MAX_BYTES);}
            catch(IOException ignored){}
        }
        try{
            byte[] data=download(z,x,y);
            // Le décodage vérifie la structure et écarte les réponses illisibles hors UI.
            if(data.length==0)return data;
            if(cache.exists()||cache.mkdirs()){
                File tmp=File.createTempFile("atlas-",".tmp",cache);
                try{try(FileOutputStream out=new FileOutputStream(tmp)){out.write(data);}
                    if(!tmp.renameTo(file))tmp.delete();
                }finally{if(tmp.exists())tmp.delete();}
                prune();
            }
            return data;
        }catch(IOException failure){
            if(file.isFile())try(FileInputStream in=new FileInputStream(file)){return read(in,AtlasVectorTile.MAX_BYTES);}
            throw failure;
        }
    }
    private byte[] download(int z,int x,int y)throws IOException{
        if(z<0||z>14||x<0||y<0||x>=(1<<z)||y>=(1<<z))throw new IOException("Tuile hors limites");
        HttpURLConnection conn=(HttpURLConnection)new URL(BASE+z+"/"+x+"/"+y+".pbf").openConnection();
        conn.setConnectTimeout(7000);conn.setReadTimeout(7000);
        conn.setRequestProperty("User-Agent","RouteContee/Atlas (Android; OpenStreetMap)");
        conn.setRequestProperty("Accept","application/vnd.mapbox-vector-tile, application/x-protobuf, */*");
        try{
            if(conn.getResponseCode()!=200)throw new IOException("Carte temporairement indisponible");
            try(InputStream in=conn.getInputStream()){return read(in,AtlasVectorTile.MAX_BYTES);}
        }finally{conn.disconnect();}
    }
    static byte[] unzip(byte[] data)throws IOException{
        if(data.length>=2&&(data[0]&255)==31&&(data[1]&255)==139){
            try(GZIPInputStream in=new GZIPInputStream(new ByteArrayInputStream(data))){return read(in,AtlasVectorTile.MAX_BYTES);}
        }return data;
    }
    private static byte[] read(InputStream in,int max)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[16384];int n;
        while((n=in.read(buffer))!=-1){
            if(Thread.currentThread().isInterrupted())throw new IOException("Annulé");
            if(out.size()+n>max)throw new IOException("Tuile trop volumineuse");
            out.write(buffer,0,n);
        }return out.toByteArray();
    }
    private synchronized void prune(){
        File[] files=cache.listFiles((dir,name)->name.endsWith(".pbf"));if(files==null)return;
        long total=0;for(File f:files)total+=f.length();
        if(total<=MAX_DISK&&files.length<=450)return;
        Arrays.sort(files,Comparator.comparingLong(File::lastModified));
        int left=files.length;for(File f:files)if(total>MAX_DISK||left>450){long length=f.length();if(f.delete()){total-=length;left--;}}
    }
    void close(){closed=true;worker.shutdownNow();main.removeCallbacksAndMessages(null);pending.clear();retry.clear();memory.evictAll();}
}
