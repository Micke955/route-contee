package com.routecontee.app;

import android.app.ActivityManager;
import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import org.json.JSONObject;

final class QwenFiles {
    static final String REV="b7ee2e8c7459c3bea99da23e3d178125a7d1713c";
    static final String TALKER="qwen-talker-0.6b-customvoice-Q4_K_M.gguf",CODEC="qwen-tokenizer-12hz-Q4_K_M.gguf";
    static final long[] SIZES={604878080L,254974752L};
    static final String[] HASHES={"b3a7e6613d80f8a703c06267fc1e94d48ce91932ab82ab6e31c50f4ca4868e1e","cf3788b4d50aaa665fb6e57c170396aae03a3555fea52d2b5d0cda902d658039"};
    private QwenFiles() { }
    static File models(Context c){File d=new File(c.getFilesDir(),"qwen-models");d.mkdirs();return d;}
    static File audio(Context c){File d=new File(c.getFilesDir(),"qwen-audio");d.mkdirs();return d;}
    static ActivityManager.MemoryInfo memory(Context c) {
        ActivityManager.MemoryInfo info=new ActivityManager.MemoryInfo();
        ((ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(info);return info;
    }
    static boolean memoryPressure(Context c) {
        ActivityManager.MemoryInfo info=memory(c);
        return QwenMemory.pressured(info.availMem,info.threshold,info.lowMemory);
    }
    static String memoryStatus(Context c) {
        ActivityManager.MemoryInfo info=memory(c);
        return "RAM disponible : "+(info.availMem/(1024*1024))+" Mio / "+(info.totalMem/(1024*1024))+" Mio";
    }
    static void checkMemory(Context c)throws IOException {
        ActivityManager.MemoryInfo info=memory(c);
        if(QwenMemory.pressured(info.availMem,info.threshold,info.lowMemory))
            throw new IOException("Android signale une pression mémoire. "+memoryStatus(c)+". Fermez d’autres applications puis réessayez.");
    }
    static boolean modelsReady(Context c) {
        File d=models(c);
        return new File(d,TALKER).length()==SIZES[0] && new File(d,CODEC).length()==SIZES[1] && new File(d,"verified-"+REV).isFile();
    }
    static String voice(Context c){return c.getSharedPreferences("qwen",0).getString("voice","ryan");}
    /** Qwen remplace la voix Android dès l'installation ; nouvelle clé pour l'activer aussi après une mise à jour. */
    static final String AUTOMATIC="automatic-2";
    static boolean automatic(Context c){return c.getSharedPreferences("qwen",0).getBoolean(AUTOMATIC,true);}
    static File fragment(Context c,String text,String voice) {
        try{return new File(audio(c),"intro-"+hash((REV+"|pcm-v1|"+voice+"|"+text).getBytes(StandardCharsets.UTF_8))+".wav");}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    static boolean enabled(Context c){return c.getSharedPreferences("qwen",0).getBoolean("enabled",true);}
    static String hash(byte[] bytes) throws Exception {
        StringBuilder s=new StringBuilder();for(byte b:MessageDigest.getInstance("SHA-256").digest(bytes))s.append(String.format(java.util.Locale.US,"%02x",b&255));return s.toString();
    }
    static File story(Context c,NarrationLogic.Poi p,String voice) {
        try {return new File(audio(c),p.id+"-"+hash((REV+"|pcm-v1|"+voice+"|"+p.text).getBytes(StandardCharsets.UTF_8))+".wav");}
        catch(Exception e){throw new IllegalStateException(e);}
    }
    static boolean ready(File file){return file.isFile() && file.length()>44;}
    static int readyCount(Context c,TripStore.Trip trip) {
        if(trip==null)return 0;int count=0;String voice=voice(c);
        for(NarrationLogic.Poi p:trip.places)if(ready(story(c,p,voice)))count++;
        return count;
    }
    @SuppressWarnings("deprecation")
    static boolean running(Context c) {
        ActivityManager m=(ActivityManager)c.getSystemService(Context.ACTIVITY_SERVICE);
        for(ActivityManager.RunningServiceInfo s:m.getRunningServices(100))
            if(QwenService.class.getName().equals(s.service.getClassName()))return true;
        return false;
    }
    static void state(Context c,String message,boolean working) {
        try {
            AtomicFile f=new AtomicFile(new File(c.getFilesDir(),"qwen-state.json"));FileOutputStream stream=null;
            try {
                stream=f.startWrite();stream.write(new JSONObject().put("message",message).put("working",working).toString().getBytes(StandardCharsets.UTF_8));f.finishWrite(stream);
            }catch(Exception e){if(stream!=null)f.failWrite(stream);}
        }catch(Exception ignored) { }
    }
    static String state(Context c) {
        try {
            // Avoid AtomicFile.openRead here: a reader must not remove a writer's .new file.
            File f=new File(c.getFilesDir(),"qwen-state.json");
            byte[] data=java.nio.file.Files.readAllBytes(f.toPath());
            JSONObject o=new JSONObject(new String(data,StandardCharsets.UTF_8));
            String suffix=o.optBoolean("working") && !running(c)?"\nTraitement interrompu : vous pouvez reprendre.":"";
            return o.getString("message")+suffix;
        }catch(Exception e){return "Téléchargez le modèle, puis faites un essai court.";}
    }
    static void merge(List<File> chunks,File target) throws IOException {
        File temp=new File(target.getPath()+".part");
        try(RandomAccessFile out=new RandomAccessFile(temp,"rw")) {
            out.setLength(0);out.write(new byte[44]);long total=0;
            for(File chunk:chunks)try(InputStream in=new FileInputStream(chunk)) {
                byte[] header=new byte[44];int n=0,r;
                while(n<44 && (r=in.read(header,n,44-n))>0)n+=r;
                if(n!=44 || header[20]!=1 || header[22]!=1 || header[34]!=16)throw new IOException("Segment audio invalide");
                byte[] buffer=new byte[8192];while((r=in.read(buffer))!=-1){out.write(buffer,0,r);total+=r;}
            }
            if(total<=0 || total>24000L*2*120)throw new IOException("Récit audio trop long ou vide");
            out.seek(0);out.writeBytes("RIFF");le32(out,36+total);out.writeBytes("WAVEfmt ");le32(out,16);le16(out,1);le16(out,1);
            le32(out,24000);le32(out,48000);le16(out,2);le16(out,16);out.writeBytes("data");le32(out,total);out.getFD().sync();
        }catch(IOException e){temp.delete();throw e;}
        if(!temp.renameTo(target)){temp.delete();throw new IOException("Sauvegarde audio impossible");}
    }
    private static void le16(RandomAccessFile f,long v)throws IOException{f.write((int)v&255);f.write((int)(v>>8)&255);}
    private static void le32(RandomAccessFile f,long v)throws IOException{le16(f,v);le16(f,v>>16);}
    static void deleteFiles(File folder) {File[] files=folder.listFiles();if(files!=null)for(File f:files)if(f.isFile())f.delete();}
}
