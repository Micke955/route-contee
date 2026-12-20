package com.routecontee.app;

import android.app.ActivityManager;
import android.app.Service;
import android.content.Intent;
import android.os.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Bound to the foreground tour, in :qwen. One native generation at a time. */
public final class QwenLiveService extends Service {
    static final int GENERATE=1,RESULT=2;
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private final Handler main=new Handler(Looper.getMainLooper());
    private QwenEngine engine;
    private boolean busy;
    private volatile boolean alive;
    private final Messenger messenger=new Messenger(new Handler(Looper.getMainLooper(),this::receive));
    @Override public void onCreate(){super.onCreate();alive=true;
        File[] files=QwenFiles.audio(this).listFiles();if(files!=null)for(File file:files)if(file.getName().startsWith("live-work-") || file.getName().endsWith(".part"))file.delete();
    }
    private boolean receive(Message msg) {
        if(msg.what!=GENERATE || msg.replyTo==null)return true;
        Bundle data=msg.getData();Messenger reply=msg.replyTo;
        String token=data.getString("token",""),name=data.getString("file",""),text=data.getString("text",""),voice=data.getString("voice","");
        if(busy || !name.matches("[a-zA-Z0-9-]+\\.wav") || text.isEmpty() || text.length()>800 || !("ryan".equals(voice)||"serena".equals(voice))) {
            respond(reply,token,name,0,"Demande Qwen invalide ou calcul déjà occupé");return true;
        }
        busy=true;
        worker.execute(()->{
            long start=SystemClock.elapsedRealtime();String error="";
            try {
                if(!QwenFiles.modelsReady(this))throw new IOException("Téléchargez d’abord le modèle Qwen");
                File folder=QwenFiles.audio(this),target=new File(folder,name);
                if(!QwenFiles.ready(target)) {
                    if(folder.getUsableSpace()<50000000L+text.length()*5000L)throw new IOException("Espace insuffisant pour les voix Qwen");
                    if(engine==null) {
                        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();((ActivityManager)getSystemService(ACTIVITY_SERVICE)).getMemoryInfo(info);
                        if(info.lowMemory || info.availMem<2400L*1024*1024)throw new IOException("Qwen demande au moins 2,4 Go de mémoire disponible");
                        engine=new QwenEngine(QwenFiles.models(this));
                    }
                    List<File> pieces=new ArrayList<>();List<String> chunks=QwenText.chunks(text);
                    try {
                        for(int i=0;i<chunks.size();i++) {
                            File part=new File(folder,"live-work-"+i+".wav");pieces.add(part);engine.generate(chunks.get(i),voice,part);
                        }
                        if(alive)QwenFiles.merge(pieces,target);
                    }finally{for(File part:pieces)part.delete();}
                }
            }catch(Exception|LinkageError e){error=e.getMessage()==null?e.getClass().getSimpleName():e.getMessage();}
            final String result=error;long elapsed=SystemClock.elapsedRealtime()-start;
            main.post(()->{if(!alive)return;busy=false;respond(reply,token,name,elapsed,result);});
        });
        return true;
    }
    private void respond(Messenger reply,String token,String name,long elapsed,String error) {
        Message msg=Message.obtain(null,RESULT);Bundle b=new Bundle();b.putString("token",token);b.putString("file",name);b.putLong("elapsed",elapsed);b.putString("error",error);msg.setData(b);
        try{reply.send(msg);}catch(RemoteException ignored){}
    }
    @Override public IBinder onBind(Intent intent){return messenger.getBinder();}
    @Override public void onDestroy(){
        alive=false;worker.shutdownNow();main.removeCallbacksAndMessages(null);super.onDestroy();
        // Never free a JNI context concurrently with native inference.
        android.os.Process.killProcess(android.os.Process.myPid());
    }
}
