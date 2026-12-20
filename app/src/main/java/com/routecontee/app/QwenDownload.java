package com.routecontee.app;
import android.content.Context;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.function.Consumer;

final class QwenDownload {
    private QwenDownload() { }
    static void install(Context context,Consumer<String> progress) throws Exception {
        File directory=QwenFiles.models(context);
        String[] names={QwenFiles.TALKER,QwenFiles.CODEC};
        for(int i=0;i<names.length;i++) {
            File target=new File(directory,names[i]);
            if(target.length()==QwenFiles.SIZES[i] && verify(target,QwenFiles.HASHES[i]))continue;
            File part=new File(directory,names[i]+".part");long start=part.length();
            if(start>QwenFiles.SIZES[i]){part.delete();start=0;}
            if(directory.getUsableSpace()<QwenFiles.SIZES[i]-start+150000000L)throw new IOException("Espace insuffisant pour le modèle");
            if(start<QwenFiles.SIZES[i]) {
                HttpURLConnection c=(HttpURLConnection)new URL("https://huggingface.co/Serveurperso/Qwen3-TTS-GGUF/resolve/"+QwenFiles.REV+"/"+names[i]).openConnection();
                c.setConnectTimeout(15000);c.setReadTimeout(30000);
                c.setRequestProperty("User-Agent","RouteContee/0.4 (https://github.com/Micke955/route-contee)");
                if(start>0)c.setRequestProperty("Range","bytes="+start+"-");
                try {
                    int code=c.getResponseCode();
                    if(code!=200 && code!=206)throw new IOException("Téléchargement HTTP "+code+". Vous pouvez reprendre.");
                    if(code==200)start=0;
                    if(code==206 && (c.getHeaderField("Content-Range")==null || !c.getHeaderField("Content-Range").startsWith("bytes "+start+"-")))throw new IOException("Reprise incohérente");
                    try(InputStream in=c.getInputStream();FileOutputStream out=new FileOutputStream(part,start>0)) {
                        byte[] buffer=new byte[65536];int n;long done=start,last=0;
                        while((n=in.read(buffer))!=-1) {
                            out.write(buffer,0,n);done+=n;
                            if(done>QwenFiles.SIZES[i])throw new IOException("Fichier plus grand que prévu");
                            if(System.currentTimeMillis()-last>1000){progress.accept("Modèle "+(i+1)+" / 2 · "+(done/1000000)+" / "+(QwenFiles.SIZES[i]/1000000)+" Mo");last=System.currentTimeMillis();}
                        }
                        out.getFD().sync();
                    }
                } finally {c.disconnect();}
            }
            progress.accept("Vérification du modèle "+(i+1)+" / 2…");
            if(part.length()!=QwenFiles.SIZES[i])throw new IOException("Téléchargement incomplet : relancez pour reprendre");
            if(!verify(part,QwenFiles.HASHES[i])){part.delete();throw new IOException("Modèle corrompu : relancez le téléchargement");}
            if(target.exists() && !target.delete())throw new IOException("Ancien modèle inaccessible");
            if(!part.renameTo(target))throw new IOException("Sauvegarde du modèle impossible");
        }
        if(!new File(directory,"verified-"+QwenFiles.REV).exists() && !new File(directory,"verified-"+QwenFiles.REV).createNewFile())throw new IOException("Validation du modèle impossible");
    }
    private static boolean verify(File file,String expected) throws Exception {
        MessageDigest hash=MessageDigest.getInstance("SHA-256");
        try(InputStream in=new FileInputStream(file)){byte[] b=new byte[65536];int n;while((n=in.read(b))!=-1)hash.update(b,0,n);}
        StringBuilder text=new StringBuilder();for(byte b:hash.digest())text.append(String.format(java.util.Locale.US,"%02x",b&255));
        return expected.equals(text.toString());
    }
}
