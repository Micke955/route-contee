package com.routecontee.app;

import android.content.*;
import android.os.*;
import java.io.File;

/** Main-process IPC owner. The next job is selected after each result, never accumulated. */
final class QwenLiveClient implements AutoCloseable {
    interface Listener {void connected();void completed(File file,long millis,String error);void disconnected();}
    private final Context context;
    private final Listener listener;
    private final String voice;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final Messenger replies=new Messenger(new Handler(Looper.getMainLooper(),this::receive));
    private Messenger remote;
    private boolean bound,closed;
    private String token;
    private File pending;
    private int sequence;
    private final ServiceConnection connection=new ServiceConnection(){
        public void onServiceConnected(ComponentName n,IBinder b){if(closed)return;remote=new Messenger(b);listener.connected();}
        public void onServiceDisconnected(ComponentName n){lost();}
        public void onBindingDied(ComponentName n){lost();}
        public void onNullBinding(ComponentName n){lost();}
    };
    QwenLiveClient(Context context,String voice,Listener listener){this.context=context;this.voice=voice;this.listener=listener;}
    void connect(){
        try{bound=context.bindService(new Intent(context,QwenLiveService.class),connection,Context.BIND_AUTO_CREATE);if(!bound)main.post(this::lost);}
        catch(Exception e){main.post(this::lost);}
    }
    private void lost(){if(closed)return;close();listener.disconnected();}
    boolean idle(){return !closed && remote!=null && token==null;}
    void generate(File file,String text) {
        if(!idle())return;
        token=Integer.toString(++sequence);pending=file;
        Message m=Message.obtain(null,QwenLiveService.GENERATE);Bundle b=new Bundle();b.putString("token",token);b.putString("file",file.getName());b.putString("text",text);b.putString("voice",voice);m.setData(b);m.replyTo=replies;
        try{remote.send(m);}catch(RemoteException e){lost();}
    }
    private boolean receive(Message msg) {
        if(closed || msg.what!=QwenLiveService.RESULT)return true;
        Bundle b=msg.getData();if(token==null || !token.equals(b.getString("token")))return true;
        File file=pending;token=null;pending=null;
        listener.completed(file,b.getLong("elapsed"),b.getString("error",""));return true;
    }
    public void close(){if(closed)return;closed=true;main.removeCallbacksAndMessages(null);if(bound){bound=false;context.unbindService(connection);}remote=null;token=null;pending=null;}
}
