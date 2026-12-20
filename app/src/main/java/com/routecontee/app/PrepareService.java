package com.routecontee.app;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Preparation survives activity recreation and screen-off; cancelled downloads never replace the cache. */
public final class PrepareService extends Service {
    private static final String STOP="com.routecontee.app.CANCEL_PREPARATION",CHANNEL="trip-download";
    public static volatile boolean running;
    public static volatile String status="Choisissez un départ et une destination.";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private volatile boolean alive;
    private boolean finished;
    private PowerManager.WakeLock wake;
    @Override public void onCreate() {
        super.onCreate();alive=true;
        ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(
                new NotificationChannel(CHANNEL,"Préparation des trajets",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public int onStartCommand(Intent intent,int flags,int id) {
        if(intent==null || STOP.equals(intent.getAction())) {stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        if(TourService.running || QwenFiles.running(this)){finished=true;status="Arrêtez la visite avant de préparer un trajet.";stopSelf();return START_NOT_STICKY;}
        try {
            status="Préparation du trajet…";
            if(Build.VERSION.SDK_INT>=29) startForeground(43,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            else startForeground(43,notification());
            running=true;
            wake=((PowerManager)getSystemService(POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"RouteContee:preparation");
            wake.setReferenceCounted(false);wake.acquire(20*60*1000L);
            final String from=intent.getStringExtra("from"),to=intent.getStringExtra("to");
            final double a=intent.getDoubleExtra("a",0),b=intent.getDoubleExtra("b",0),c=intent.getDoubleExtra("c",0),d=intent.getDoubleExtra("d",0);
            worker.execute(()-> {
                try {
                    java.util.List<double[]> via=new java.util.ArrayList<>();
                    double[] points=intent.getDoubleArrayExtra("viaPoints");
                    if(points!=null){if(points.length%2!=0 || points.length>12)throw new IllegalArgumentException("Étapes invalides");for(int n=0;n<points.length;n+=2)via.add(new double[]{points[n],points[n+1]});}
                    TripStore.Trip trip=TripDownloader.download(this,from,to,a,b,c,d,via,intent.getStringExtra("viaLabel")==null?"":intent.getStringExtra("viaLabel"),message->main.post(()->{
                        if(!alive)return;
                        status=message;
                        if(wake!=null)wake.acquire(20*60*1000L);
                        update();
                    }));
                    if(!alive || Thread.currentThread().isInterrupted())return;
                    TripStore.save(this,trip);
                    main.post(()->{
                        if(!alive)return;
                        TripStore.setEnabled(this,true);
                        finished=true;status="Prêt : "+trip.places.size()+" récits et "+trip.communes.size()+" communes repérées. "+from+" → "+to;
                        stopSelf();
                    });
                } catch(Exception e) {
                    main.post(()->{if(!alive)return;finished=true;status="Préparation impossible : "+e.getMessage()+". Le trajet précédent est conservé.";stopSelf();});
                }
            });
            update();
        } catch(Exception e) {finished=true;status="Impossible de lancer la préparation.";stopSelf();}
        return START_NOT_STICKY;
    }
    private Notification notification() {
        PendingIntent open=PendingIntent.getActivity(this,2,new Intent(this,TripActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,3,new Intent(this,PrepareService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle("Route Contée · téléchargement").setContentText(status).setContentIntent(open)
                .setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"Annuler",stop).build()).build();
    }
    private void update() {
        if(Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(43,notification());
        sendBroadcast(new Intent(TourService.ACTION_UPDATE).setPackage(getPackageName()));
    }
    @Override public void onDestroy() {
        alive=false;running=false;worker.shutdownNow();main.removeCallbacksAndMessages(null);
        if(wake!=null && wake.isHeld())wake.release();
        if(!finished)status="Préparation annulée. Le précédent trajet reste disponible.";
        stopForeground(STOP_FOREGROUND_REMOVE);
        sendBroadcast(new Intent(TourService.ACTION_UPDATE).setPackage(getPackageName()));
        super.onDestroy();
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
