package com.routecontee.app;

import android.os.SystemClock;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

final class NetClient {
    private static long nextRequest;
    private NetClient() { }
    static String get(String url) throws IOException {
        // Shared by trip preparation and live searches. No burst or parallel API requests.
        synchronized (NetClient.class) {
            long wait=nextRequest-SystemClock.elapsedRealtime();
            if(wait>0) try {Thread.sleep(wait);} catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("Téléchargement annulé",e);}
            nextRequest=SystemClock.elapsedRealtime()+1100;
        }
        if(Thread.currentThread().isInterrupted()) throw new IOException("Téléchargement annulé");
        HttpURLConnection c=(HttpURLConnection)new URL(url).openConnection();
        c.setRequestProperty("User-Agent","RouteContee/0.3 (https://github.com/Micke955/route-contee)");
        c.setRequestProperty("Accept","application/json");
        c.setConnectTimeout(10000);c.setReadTimeout(20000);
        try {
            int code=c.getResponseCode();
            if(code!=200) throw new IOException("Service indisponible (HTTP "+code+")");
            try(InputStream in=c.getInputStream(); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
                byte[] buffer=new byte[8192];int count;
                while((count=in.read(buffer))!=-1) {
                    if(Thread.currentThread().isInterrupted()) throw new IOException("Téléchargement annulé");
                    out.write(buffer,0,count);
                    if(out.size()>12000000) throw new IOException("Réponse trop volumineuse");
                }
                return new String(out.toByteArray(),StandardCharsets.UTF_8);
            }
        } finally {c.disconnect();}
    }
}
