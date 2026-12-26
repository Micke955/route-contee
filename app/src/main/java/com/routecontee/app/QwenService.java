package com.routecontee.app;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.*;
import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

/** Runs only in :qwen. Stopping this service terminates that isolated compute process. */
public final class QwenService extends Service {
    private static final String CHANNEL="qwen-generation",STOP="com.routecontee.QWEN_STOP";
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private PowerManager.WakeLock wake;
    private final QwenCooling cooling=new QwenCooling();
    private boolean started,finished,computing;
    private volatile String message="Démarrage de Qwen…";
    private final Runnable heartbeat=new Runnable(){public void run(){
        if(!started)return;
        if(wake!=null)wake.acquire(5*60*1000L);
        // Entre deux phrases, le calcul attend de lui-même que le téléphone refroidisse ; ceci n'est qu'une sécurité.
        if(QwenCooling.status(QwenService.this)>=QwenCooling.CRITICAL){
            end("Calcul arrêté : téléphone beaucoup trop chaud. Laissez-le refroidir, puis reprenez : rien n’est perdu.");return;
        }
        if(computing && QwenFiles.memoryPressure(QwenService.this)) {
            end("Calcul arrêté : Android signale une pression mémoire. "+QwenFiles.memoryStatus(QwenService.this)+". Les audios terminés sont conservés.");return;
        }
        QwenFiles.state(QwenService.this,message,true);
        if(Build.VERSION.SDK_INT<33 || checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
            ((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).notify(44,notification());
        main.postDelayed(this,2000);
    }};
    @Override public void onCreate(){super.onCreate();((NotificationManager)getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(new NotificationChannel(CHANNEL,"Voix Qwen locale",NotificationManager.IMPORTANCE_LOW));}
    @Override public int onStartCommand(Intent intent,int flags,int id){
        if(intent==null || STOP.equals(intent.getAction())){stopSelf();return START_NOT_STICKY;}
        if(started)return START_NOT_STICKY;
        try {
            if(Build.VERSION.SDK_INT>=29)startForeground(44,notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);else startForeground(44,notification());
            started=true;PowerManager power=(PowerManager)getSystemService(POWER_SERVICE);wake=power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"RouteContee:qwen");wake.setReferenceCounted(false);wake.acquire(5*60*1000L);main.post(heartbeat);
            String mode=intent.getStringExtra("mode"),voice=intent.getStringExtra("voice");
            computing=!"download".equals(mode);
            worker.execute(()->{
                try {
                    if("download".equals(mode)) {QwenDownload.install(this,s->message=s);main.post(()->end("Modèle Qwen installé. Faites maintenant l’essai court."));return;}
                    if(!QwenFiles.modelsReady(this))throw new IOException("Téléchargez d’abord le modèle Qwen");
                    QwenFiles.checkMemory(this);
                    if(!"ryan".equals(voice) && !"serena".equals(voice))throw new IOException("Voix inconnue");
                    File folder=QwenFiles.audio(this);File[] old=folder.listFiles();if(old!=null)for(File f:old)if(f.getName().startsWith("work-") || f.getName().endsWith(".part"))f.delete();
                    TripStore.Trip trip="trip".equals(mode)?TripStore.load(this):null;
                    if("trip".equals(mode) && trip==null)throw new IOException("Préparez un trajet avant les voix");
                    List<NarrationLogic.Poi> places=trip==null?java.util.Collections.singletonList(new NarrationLogic.Poi(0,"Essai",0,0,"Bonjour. Bienvenue dans Route Contée. Je vous accompagne pour découvrir les histoires et les paysages de votre voyage.",10000)):trip.places;
                    long required=50000000;
                    for(NarrationLogic.Poi p:places)if(trip==null || !QwenFiles.ready(QwenFiles.story(this,p,voice)))required+=p.text.length()*5000L;
                    if(folder.getUsableSpace()<required)throw new IOException("Espace insuffisant pour les récits audio (environ "+(required/1000000)+" Mo requis)");
                    message="Chargement Qwen en mémoire réduite…";
                    QwenPlan plan=new QwenPlan(0);
                    long left=0;
                    if(trip!=null)for(NarrationLogic.Poi p:places)if(!QwenFiles.ready(QwenFiles.story(this,p,voice)))left+=p.text.length();
                    try(QwenEngine engine=new QwenEngine(QwenFiles.models(this))){
                        // Les phrases « à droite, à gauche » d'abord : la visite n'aura plus à les calculer en route.
                        if(trip!=null)for(String text:QwenPlan.INTROS) {
                            File target=QwenFiles.fragment(this,text,voice);
                            if(QwenFiles.ready(target))continue;
                            coolDown();
                            message="Préparation des annonces : "+text;
                            QwenFiles.checkMemory(this);
                            File segment=new File(folder,"work-intro.wav");engine.generate(text,voice,segment);
                            QwenFiles.merge(java.util.Collections.singletonList(segment),target);segment.delete();
                        }
                        for(int i=0;i<places.size();i++) {
                            NarrationLogic.Poi p=places.get(i);
                            File target=trip==null?new File(folder,"sample-"+voice+".wav"):QwenFiles.story(this,p,voice);
                            if(trip!=null && QwenFiles.ready(target))continue;
                            List<String> texts=QwenText.chunks(p.text);List<File> segments=new ArrayList<>();
                            for(int n=0;n<texts.size();n++) {
                                coolDown();
                                long begun=SystemClock.elapsedRealtime();
                                message=(trip==null?"Essai Qwen":"Récit "+(i+1)+" / "+places.size()+" · "+p.title)+" · partie "+(n+1)+" / "+texts.size()+(plan.rate()>0 && trip!=null?"\nReste "+QwenPlan.remaining(left,plan.rate())+", hors pauses":"");
                                QwenFiles.checkMemory(this);
                                File segment=new File(folder,"work-"+n+".wav");engine.generate(texts.get(n),voice,segment);segments.add(segment);
                                left-=texts.get(n).length();plan.observe(texts.get(n).length(),SystemClock.elapsedRealtime()-begun);
                            }
                            QwenFiles.merge(segments,target);for(File segment:segments)segment.delete();
                        }
                    }
                    main.post(()->end(trip==null?"Essai prêt. Touchez Écouter l’essai pour vérifier la voix et sa vitesse de préparation.":"Les voix Qwen du trajet sont prêtes. Vous pouvez les activer pour la visite."));
                }catch(Exception|LinkageError e){main.post(()->end("Qwen arrêté : "+e.getMessage()+". Les audios terminés sont conservés."));}
            });
        }catch(Exception e){finished=true;message="Impossible de lancer Qwen.";stopSelf();}
        return START_NOT_STICKY;
    }
    /** Attend que le téléphone refroidisse, sans perdre le travail fait. */
    private void coolDown() throws InterruptedException {
        String before=message;
        cooling.breathe(QwenCooling.status(this),SystemClock.elapsedRealtime());
        while(cooling.rest(QwenCooling.status(this),SystemClock.elapsedRealtime())) {
            message="Pause : le téléphone refroidit. Le calcul reprendra tout seul.\n"+before;
            Thread.sleep(5000);
        }
    }
    private void end(String text){finished=true;message=text;QwenFiles.state(this,message,false);stopSelf();}
    private Notification notification(){
        PendingIntent open=PendingIntent.getActivity(this,4,new Intent(this,QwenActivity.class),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,5,new Intent(this,QwenService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.stat_sys_download).setContentTitle("Route Contée · Qwen local").setContentText(message).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(open).addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"Arrêter",stop).build()).build();
    }
    @Override public void onDestroy(){
        started=false;main.removeCallbacksAndMessages(null);worker.shutdownNow();
        if(!finished)QwenFiles.state(this,"Calcul arrêté. Les modèles et récits terminés sont conservés. Vous pouvez reprendre.",false);
        if(wake!=null && wake.isHeld())wake.release();stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
        // No JNI object is freed concurrently with inference; the main app is a different process.
        android.os.Process.killProcess(android.os.Process.myPid());
    }
    @Override public IBinder onBind(Intent intent){return null;}
}
